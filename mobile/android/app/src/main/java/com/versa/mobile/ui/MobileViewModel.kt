package com.versa.mobile.ui

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.ContentValues
import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import coil3.ImageLoader
import com.versa.mobile.cast.CastForegroundService
import com.versa.mobile.cast.CastNetworkHelper
import com.versa.mobile.cast.CastUiState
import com.versa.mobile.cast.FanqieCastExporter
import com.versa.mobile.cast.FanqieCastMode
import com.versa.mobile.cast.castMediaKindForMode
import com.versa.mobile.cast.normalizeManualTvLocation
import com.versa.mobile.cast.shouldAutoForwardSessionToCast
import com.versa.mobile.core.AuthStatus
import com.versa.mobile.core.CastControlRequest
import com.versa.mobile.core.CastDevice
import com.versa.mobile.core.CastStartRequest
import com.versa.mobile.core.CastStatus
import com.versa.mobile.core.ChannelKind
import com.versa.mobile.core.ChannelTab
import com.versa.mobile.core.Comment
import com.versa.mobile.core.CompanionPeer
import com.versa.mobile.core.CompanionStatus
import com.versa.mobile.core.CoreClient
import com.versa.mobile.core.CoreEvent
import com.versa.mobile.core.CoreException
import com.versa.mobile.core.CoreJson
import com.versa.mobile.core.CoreRuntime
import com.versa.mobile.core.CoreStart
import com.versa.mobile.core.Detail
import com.versa.mobile.core.DiskEntry
import com.versa.mobile.core.DouyinChat
import com.versa.mobile.core.DouyinChatMsg
import com.versa.mobile.core.DouyinComment
import com.versa.mobile.core.DouyinFolder
import com.versa.mobile.core.DouyinProfile
import com.versa.mobile.core.DouyinShareFriend
import com.versa.mobile.core.DouyinUserCard
import com.versa.mobile.core.ErrorAction
import com.versa.mobile.core.ErrorDetail
import com.versa.mobile.core.FeedPage
import com.versa.mobile.core.InteractAction
import com.versa.mobile.core.InteractRequest
import com.versa.mobile.core.LiveGroup
import com.versa.mobile.core.MediaCard
import com.versa.mobile.core.Mode
import com.versa.mobile.core.ModeInfo
import com.versa.mobile.core.NativeCrash
import com.versa.mobile.core.NativeReverseBridge
import com.versa.mobile.core.PairRequest
import com.versa.mobile.core.PlayActions
import com.versa.mobile.core.PlayRequest
import com.versa.mobile.core.PlaySession
import com.versa.mobile.core.QrStart
import com.versa.mobile.core.ReadChapter
import com.versa.mobile.core.ReadProgress
import com.versa.mobile.core.SearchResponse
import com.versa.mobile.core.SuggestResponse
import com.versa.mobile.core.ToastLevel
import com.versa.mobile.core.TvPreset
import com.versa.mobile.core.TvSettings
import com.versa.mobile.core.TvSourceInput
import com.versa.mobile.core.TvboxSources
import com.versa.mobile.core.WebLoginSite
import com.versa.mobile.core.episodeIndex
import com.versa.mobile.image.CoverImages
import com.versa.mobile.player.PlaybackController
import com.versa.mobile.ui.theme.AppThemeStyle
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
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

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
    data class Crashed(val report: String) : CoreUi
}

/** Bottom navigation tabs on phone: 首页 / 关注(免登录平台显示为收藏) / 历史 / 我的. */
enum class HomeTab(val label: String) {
    BROWSE("首页"),
    FOLLOW("关注"),
    HISTORY("历史"),
    SETTINGS("我的"),
}

/** Layered Settings sub-pages so the main Settings screen stays compact and scannable. */
enum class SettingsSubPage(val title: String) {
    THEME("外观与主题风格"),
    SOURCES("片源与订阅管理"),
    ACCOUNTS("平台账号与登录"),
    PLAYBACK("播放与画面设置"),
    DANMAKU("弹幕与字幕设置"),
    PLATFORMS("平台显隐管理"),
    NETWORK("网络代理与伴侣同步"),
    UPDATE("软件更新与关于"),
}

data class BatchImportUi(
    val running: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val succeeded: Int = 0,
    val currentName: String = "",
)

/** Full-screen overlay routes pushed above the bottom navigation tabs. */
sealed interface OverlayRoute {
    data object Search : OverlayRoute
    data class Detail(val card: MediaCard) : OverlayRoute
    data class LongPlayer(val live: Boolean) : OverlayRoute
    data object ShortFeed : OverlayRoute
    data object Reader : OverlayRoute
    data class DouyinProfile(val secUid: String, val authorName: String = "", val avatarUrl: String = "") : OverlayRoute
    data class DouyinChatDetail(val chat: DouyinChat) : OverlayRoute
}

enum class OpenAction { DETAIL, LONG_PLAYER, LIVE_PLAYER, SHORT_FEED }

fun openActionFor(card: MediaCard): OpenAction = when {
    card.isLive || card.source == Mode.LIVE -> OpenAction.LIVE_PLAYER
    card.source.vertical || card.isVertical -> OpenAction.SHORT_FEED
    card.source == Mode.BILI || card.source == Mode.YOUTUBE ->
        if (card.totalEpisodes > 1) OpenAction.DETAIL else OpenAction.LONG_PLAYER
    else -> OpenAction.DETAIL
}

enum class ReaderTheme(val label: String, val bgHex: Long, val inkHex: Long, val dimHex: Long) {
    NIGHT("暗夜", 0xFF111318, 0xFFD8D6CF, 0xFF7D8390),
    SEPIA("羊皮纸", 0xFFF4ECD8, 0xFF332B1E, 0xFF7A6D59),
    GREEN("护眼绿", 0xFFDCECD9, 0xFF203324, 0xFF5D7662),
    LIGHT("纯净白", 0xFFFAFAFA, 0xFF1E222A, 0xFF707784),
}

data class FeedState(
    val load: Load<FeedPage> = Load.Loading,
    val filter: Map<String, String> = emptyMap(),
    val loadingMore: Boolean = false,
)

data class DouyinProfileTabState(
    val items: List<MediaCard> = emptyList(),
    val nextCursor: String = "",
    val hasMore: Boolean = false,
    val initial: Load<Unit> = Load.Loading,
    val loadingMore: Boolean = false,
    val moreError: ErrorDetail? = null,
)

data class DetailUi(
    val card: MediaCard,
    val load: Load<Detail> = Load.Loading,
    val routeId: String = "",
    val group: Int = 0,
)

data class ReaderUi(
    val book: MediaCard,
    val chapter: Load<ReadChapter>,
    val top: Int = 0,
    val gen: Int = 0,
)

const val READER_AT_END = -1
const val READER_FONT_MIN = 14
const val READER_FONT_MAX = 30
const val READER_FONT_DEFAULT = 19
const val NEED_SOURCE = "need_source"

private fun MediaCard.reservationOnly() = extra["reservationOnly"] == JsonPrimitive(true)

data class PlaybackQueue(val cards: List<MediaCard>, val index: Int, val feedKey: String?) {
    val current: MediaCard get() = cards[index]

    fun step(delta: Int): PlaybackQueue? = (index + delta).takeIf { it in cards.indices }?.let { copy(index = it) }

    fun append(items: List<MediaCard>): PlaybackQueue {
        val action = openActionFor(current)
        val playable = items.filter { !it.reservationOnly() && (action != OpenAction.LONG_PLAYER || openActionFor(it) == action) }
        return copy(cards = cards + playable)
    }
}

data class LiveList(val groups: List<Pair<String, List<MediaCard>>>, val index: Int) {
    val flat: List<MediaCard> get() = groups.flatMap { it.second }

    fun step(delta: Int): Int? {
        val n = flat.size
        return if (n < 2) null else ((index + delta) % n + n) % n
    }
}

data class SearchUi(
    val text: String = "",
    val allSources: Boolean = false,
    val suggest: SuggestResponse = SuggestResponse(),
    val submission: SearchSubmission? = null,
) {
    fun withSuggest(r: SuggestResponse) = copy(suggest = if (r.hot.isEmpty()) r.copy(hot = suggest.hot) else r)
}

data class SearchSubmission(
    val query: String,
    val mode: Mode?,
    val load: Load<SearchResponse> = Load.Loading,
)

data class QrLoginUi(val mode: Mode, val start: Load<QrStart> = Load.Loading, val message: String = "", val retry: Boolean = false)
internal data class WebLoginUi(
    val site: WebLoginSite,
    val importing: Boolean = false,
    val error: String = "",
    val prefillPhone: String = "",
    val smsFirst: Boolean = false,
)
data class CookieImportUi(val mode: Mode, val busy: Boolean = false, val error: String = "")
data class PairUi(val peer: CompanionPeer, val code: String = "", val busy: Boolean = false, val error: String = "")
data class ToastUi(val message: String, val level: ToastLevel, val id: Long)
data class DiskUi(val sourceId: String, val sourceName: String, val path: List<String> = listOf("/"), val entries: Load<List<DiskEntry>> = Load.Loading)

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
    if (visible.isEmpty()) return ModeVisibilityUpdate(settings = settings, blockedLastVisible = true)
    val nextDefault = if (settings.defaultMode in nextHidden) visible.first() else settings.defaultMode
    val nextActive = if (activeMode in nextHidden) visible.first() else null
    return ModeVisibilityUpdate(
        settings = settings.copy(hiddenModes = nextHidden, defaultMode = nextDefault),
        fallbackActiveMode = nextActive,
    )
}

internal fun liveListFor(card: MediaCard, list: List<MediaCard>): LiveList {
    val lives = list.filter { it.isLive || it.source == Mode.LIVE }
        .let { if (it.any { c -> c.source == card.source && c.id == card.id }) it else listOf(card) + it }
        .distinctBy { "${it.source.id}:${it.id}" }
    val groupNames = lives.map { it.extra["group"]?.jsonPrimitive?.contentOrNull.orEmpty() }
    val distinctNonEmpty = groupNames.filter { it.isNotEmpty() }.distinct()
    val groups = if (distinctNonEmpty.size > 1) {
        val grouped = LinkedHashMap<String, MutableList<MediaCard>>()
        lives.forEachIndexed { i, c ->
            grouped.getOrPut(groupNames[i].ifEmpty { "其他" }) { mutableListOf() }.add(c)
        }
        grouped.entries.map { it.key to it.value.toList() }
    } else {
        listOf("" to lives)
    }
    val flatIndex = groups.flatMap { it.second }.indexOfFirst { it.source == card.source && it.id == card.id }.coerceAtLeast(0)
    return LiveList(groups, flatIndex)
}

internal fun modeSupportsQrLogin(mode: Mode): Boolean =
    mode != Mode.TVBOX && mode != Mode.LIVE && mode != Mode.TIKTOK && mode != Mode.FANQIE

class MobileViewModel(app: Application) : AndroidViewModel(app) {
    var core by mutableStateOf<CoreUi>(CoreUi.Starting)
        private set
    var client: CoreClient? = null
        private set
    var imageLoader by mutableStateOf<ImageLoader?>(null)
        private set
    private var bridge: NativeReverseBridge? = null

    // --- theme & local favorites ---
    private val themePrefs = app.getSharedPreferences("versa_theme", Context.MODE_PRIVATE)
    var themeStyle by mutableStateOf(AppThemeStyle.fromId(themePrefs.getString("style", null)))
        private set
    private val favoritesStore = LocalFavoritesStore(app)
    var localFavorites by mutableStateOf(favoritesStore.load())
        private set
    private val foldersStore = CollectionFoldersStore(app)
    var collectionFolders by mutableStateOf(foldersStore.load())
        private set
    var videoDownloading by mutableStateOf(false)
        private set
    var douyinChats by mutableStateOf<Load<List<DouyinChat>>?>(null)
        private set
    var douyinEmojis by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var douyinComments by mutableStateOf<Load<List<DouyinComment>>?>(null)
        private set
    var douyinShareFriends by mutableStateOf<Load<List<DouyinShareFriend>>?>(null)
        private set
    var douyinProfile by mutableStateOf<Load<DouyinProfile>?>(null)
        private set
    var douyinMe by mutableStateOf<Load<DouyinProfile>?>(null)
        private set
    val douyinProfileTabs = mutableStateMapOf<String, DouyinProfileTabState>()
    val douyinCommentReplies = mutableStateMapOf<String, Load<List<DouyinComment>>>()
    var douyinFolders by mutableStateOf<Load<List<DouyinFolder>>?>(null)
        private set
    var douyinSearchUsers by mutableStateOf<Load<List<DouyinUserCard>>?>(null)
        private set
    var douyinSearchLive by mutableStateOf<Load<List<MediaCard>>?>(null)
        private set
    var douyinChatSending by mutableStateOf(false)
        private set
    var commentPosting by mutableStateOf(false)
        private set
    var followChannelId by mutableStateOf<String?>(null)
        private set

    // --- navigation ---
    var tab by mutableStateOf(HomeTab.BROWSE)
        private set
    var settingsSubPage by mutableStateOf<SettingsSubPage?>(null)
        private set
    val overlays = mutableStateListOf<OverlayRoute>()
    val topOverlay: OverlayRoute? get() = overlays.lastOrNull()
    var modePickerOpen by mutableStateOf(false)
    var proxyDialogOpen by mutableStateOf(false)
    var companionSheetOpen by mutableStateOf(false)
    var inPictureInPicture by mutableStateOf(false)

    private val _exit = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val exitRequests: SharedFlow<Unit> = _exit
    private var lastBackAt = 0L

    // --- browsing ---
    private val modePrefs = app.getSharedPreferences("versa_browsing", Context.MODE_PRIVATE)
    private var channelsJob: Job? = null

    var modes by mutableStateOf(Mode.entries.map { ModeInfo(it) })
        private set
    var mode by mutableStateOf(Mode.TVBOX)
        private set
    var channels by mutableStateOf<Load<List<ChannelTab>>>(Load.Loading)
        private set
    var channelId by mutableStateOf<String?>(null)
        private set
    val feeds = mutableStateMapOf<String, FeedState>()
    var detail by mutableStateOf<DetailUi?>(null)
        private set

    // --- playback ---
    var settings by mutableStateOf(TvSettings())
        private set
    var danmakuMaxLines by mutableIntStateOf(modePrefs.getInt("danmaku_max_lines", 0))
        private set

    fun updateDanmakuMaxLines(lines: Int) {
        val v = lines.coerceIn(0, 12)
        danmakuMaxLines = v
        modePrefs.edit().putInt("danmaku_max_lines", v).apply()
    }
    val playback = PlaybackController(
        context = app,
        scope = viewModelScope,
        client = { client },
        settings = { settings },
        onEnded = ::onPlaybackEnded,
        onAudioStep = { delta -> episodeStep(delta) },
    )
    var playbackQueue by mutableStateOf<PlaybackQueue?>(null)
        private set
    var liveList by mutableStateOf<LiveList?>(null)
        private set
    internal var playOrigin by mutableStateOf<MediaCard?>(null)
        private set
    private var resolveJob: Job? = null
    private var routePrefetchJob: Job? = null
    private val prefetched = HashMap<String, PlaySession>()
    private val prefetchedAt = HashMap<String, Long>()
    var readyRouteIds by mutableStateOf<Set<String>>(emptySet())
        private set
    private val triedRouteIds = LinkedHashSet<String>()
    private var lastRequestedStartSec: Int = 0
    var comments by mutableStateOf<Load<List<Comment>>?>(null)
        private set
    var relatedWorks by mutableStateOf<Load<List<MediaCard>>?>(null)
        private set
    private var relatedWorksForId: String? = null
    private var relatedWorksJob: Job? = null
    var playerDetail by mutableStateOf<Detail?>(null)
        private set
    private var playerDetailForKey: String? = null
    private var playerDetailJob: Job? = null

    /** True when Douyin / TikTok is playing edge-to-edge directly inside the Browse tab. */
    val inlineShortFeedActive: Boolean
        get() = tab == HomeTab.BROWSE &&
            (mode == Mode.DOUYIN || mode == Mode.TIKTOK) &&
            currentChannel()?.kind != ChannelKind.LIVE &&
            topOverlay == null

    /** True when Ximalaya audio is playing while the player overlay is minimized to the mini bar. */
    val hasMiniAudioBar: Boolean
        get() = topOverlay !is OverlayRoute.LongPlayer && playback.isAudioSession && playback.session != null

    // --- search, history, auth, companion, tvbox ---
    var search by mutableStateOf(SearchUi())
        private set
    var history by mutableStateOf<Load<List<MediaCard>>>(Load.Loading)
        private set
    var auth by mutableStateOf(AuthStatus())
        private set
    var qrLogin by mutableStateOf<QrLoginUi?>(null)
        private set
    private var qrLoginJob: Job? = null
    internal var webLogin by mutableStateOf<WebLoginUi?>(null)
        private set
    var loginHubMode by mutableStateOf<Mode?>(null)
        private set
    var cookieImport by mutableStateOf<CookieImportUi?>(null)
        private set
    var companion by mutableStateOf(CompanionStatus())
        private set
    var peers by mutableStateOf<Load<List<CompanionPeer>>?>(null)
        private set
    var pairing by mutableStateOf<PairUi?>(null)
        private set
    var sources by mutableStateOf<Load<TvboxSources>>(Load.Loading)
        private set
    var presets by mutableStateOf<List<TvPreset>>(emptyList())
        private set
    var addingSource by mutableStateOf(false)
        private set
    var batchImport by mutableStateOf(BatchImportUi())
        private set
    private val sourcePrefs = app.getSharedPreferences("versa_sources", Context.MODE_PRIVATE)
    var disk by mutableStateOf<DiskUi?>(null)
        private set
    var liveGroups by mutableStateOf<Load<List<LiveGroup>>>(Load.Loading)
        private set
    var toast by mutableStateOf<ToastUi?>(null)
        private set

    // --- update ---
    var update by mutableStateOf<UpdateUi>(UpdateUi.Idle)
        private set
    private var updateJob: Job? = null

    // --- reader ---
    var reader by mutableStateOf<ReaderUi?>(null)
        private set
    private val readerPrefs = app.getSharedPreferences("versa_reader", Context.MODE_PRIVATE)
    var readerFontSp by mutableIntStateOf(readerPrefs.getInt("fontSp", READER_FONT_DEFAULT))
        private set
    var readerLineHeight by mutableFloatStateOf(readerPrefs.getFloat("lineHeight", 1.8f))
        private set
    var readerTheme by mutableStateOf(
        ReaderTheme.entries.firstOrNull { it.name == readerPrefs.getString("theme", null) } ?: ReaderTheme.NIGHT,
    )
        private set
    private val _readerPages = MutableSharedFlow<Int>(extraBufferCapacity = 8)
    val readerPages: SharedFlow<Int> = _readerPages
    private var readerAt = 0
    private var readerSaveJob: Job? = null
    private var readerNext: ReadChapter? = null

    // --- LAN TV cast (DLNA / UPnP) ---
    var cast by mutableStateOf(CastUiState())
        private set
    private var castScanJob: Job? = null
    private var castOpJob: Job? = null
    private var castAutoAdvancedKey: String? = null
    private var castReaderSyncJob: Job? = null

    init {
        CastForegroundService.controller = object : CastForegroundService.Controller {
            override fun onCastTogglePlayPause() { castTogglePlayPause() }
            override fun onCastSeekForward() { castSeekBy(+15) }
            override fun onCastNextEpisode() { castStepEpisode(+1) }
            override fun onCastStopFromNotification() { stopCast() }
        }
        viewModelScope.launch { ApkInstall.events.collect(::onInstallEvent) }
        val dataDir = CoreRuntime.dataDir(app)
        val device = CoreRuntime.deviceLine(app)
        val crash = CoreRuntime.previousCrash(dataDir, device, nativeLines = null)
        if (crash == null) {
            startCore()
        } else {
            core = CoreUi.Crashed(crash)
            viewModelScope.launch {
                val native = NativeCrash.readCrashBuffer()
                if (core is CoreUi.Crashed) {
                    CoreRuntime.previousCrash(dataDir, device, native)?.let { core = CoreUi.Crashed(it) }
                }
            }
        }
    }

    fun startCore() {
        core = CoreUi.Starting
        viewModelScope.launch {
            val app = getApplication<Application>()
            when (val r = CoreRuntime.start(app, NativeReverseBridge.currentProxy(app))) {
                is CoreStart.LibraryMissing -> core = CoreUi.Missing(r.reason)
                is CoreStart.Failed -> core = CoreUi.Failed(r.message)
                is CoreStart.Ready -> {
                    val c = CoreClient(r.endpoint)
                    client = c
                    imageLoader = CoverImages.loader(app, c)
                    bridge = NativeReverseBridge(app, c, viewModelScope).also { it.start() }
                    core = CoreUi.Ready
                    launch { c.events(onConnected = { viewModelScope.launch { refreshCompanion() } }).collect(::onEvent) }
                    settings = runCatching { c.settings() }.getOrDefault(TvSettings())
                    loadModes()
                    val lastModeId = modePrefs.getString("lastMode", null)
                    selectMode(startupMode(lastModeId, settings.defaultMode, modes, settings.hiddenModes.toSet()))
                    refreshHistory()
                    launch { refreshAuth() }
                    launch { refreshCompanion() }
                    launch {
                        loadPresets()
                        autoImportDefaultSourcesIfNeeded()
                    }
                    launch { refreshCastStatus() }
                    launch { checkUpdate(silent = true) }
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

    // ---------------------------------------------------------------- back & tabs

    fun isCardInFolder(folderId: String, card: MediaCard): Boolean =
        collectionFolders.firstOrNull { it.id == folderId }?.items?.any { it.source == card.source && it.id == card.id } == true

    fun createCollectionFolder(rawName: String) {
        val name = rawName.trim()
        if (name.isEmpty()) return
        if (collectionFolders.any { it.name == name }) {
            showToast("已有同名收藏夹")
            return
        }
        val next = collectionFolders + CollectionFolder(id = "f_${System.currentTimeMillis()}", name = name)
        collectionFolders = next
        foldersStore.save(next)
        showToast("已新建收藏夹「$name」")
    }

    fun toggleCardInFolder(folderId: String, card: MediaCard) {
        val folder = collectionFolders.firstOrNull { it.id == folderId } ?: return
        val exists = folder.items.any { it.source == card.source && it.id == card.id }
        val updatedItems = if (exists) {
            folder.items.filterNot { it.source == card.source && it.id == card.id }
        } else {
            listOf(card) + folder.items
        }
        val next = collectionFolders.map { if (it.id == folderId) it.copy(items = updatedItems) else it }
        collectionFolders = next
        foldersStore.save(next)
        if (!exists) {
            showToast("已收藏到「${folder.name}」")
            val s = playback.session
            if (s != null && s.actions.canCollect && !s.actions.collected) {
                interact(InteractAction.COLLECT)
            }
        } else {
            showToast("已从「${folder.name}」移除")
        }
    }

    /** Downloads the currently playing video stream directly into Android Movies/Versa gallery. */
    fun downloadCurrentVideo() {
        val s = playback.session
        val c = client
        if (s == null || c == null || s.streamUrl.isBlank()) {
            showToast("当前没有可下载的视频流", ToastLevel.WARN)
            return
        }
        if (s.isLive) {
            showToast("直播不支持下载", ToastLevel.WARN)
            return
        }
        if (videoDownloading) {
            showToast("正在下载视频，请稍候…")
            return
        }
        videoDownloading = true
        showToast("开始下载视频到相册…")
        val app = getApplication<Application>()
        val safeTitle = s.title.ifBlank { s.id }
            .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_")
            .take(36)
        val fileName = "Versa_${safeTitle}_${System.currentTimeMillis() % 10000}.mp4"
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val req = okhttp3.Request.Builder().url(s.streamUrl).get().build()
                    c.http.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) error("HTTP ${resp.code}")
                        val body = resp.body ?: error("视频流为空")
                        val values = ContentValues().apply {
                            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Versa")
                                put(MediaStore.Video.Media.IS_PENDING, 1)
                            }
                        }
                        val resolver = app.contentResolver
                        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                            ?: error("无法创建相册视频文件")
                        try {
                            resolver.openOutputStream(uri)?.use { out ->
                                body.byteStream().copyTo(out, bufferSize = 32 * 1024)
                            } ?: error("无法写入视频文件")
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                values.clear()
                                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                                resolver.update(uri, values, null, null)
                            }
                        } catch (t: Throwable) {
                            runCatching { resolver.delete(uri, null, null) }
                            throw t
                        }
                    }
                    fileName
                }
            }
            videoDownloading = false
            res.onSuccess {
                showToast("视频已保存到相册 Movies/Versa")
            }.onFailure { e ->
                showToast("下载失败：${e.message ?: "请重试"}", ToastLevel.ERROR)
            }
        }
    }

    fun loadDouyinFolders(force: Boolean = false) {
        val c = client ?: return
        if (!isSignedIn(Mode.DOUYIN)) return
        if (!force && douyinFolders is Load.Ready) return
        douyinFolders = Load.Loading
        viewModelScope.launch {
            douyinFolders = runCatching { c.douyinFolders() }.fold({ Load.Ready(it) }, { Load.Failed(errorOf(it)) })
        }
    }

    fun createDouyinFolder(rawName: String, onCreated: () -> Unit = {}) {
        val c = client ?: return
        val name = rawName.trim()
        if (name.isEmpty()) return
        viewModelScope.launch {
            runCatching { c.createDouyinFolder(name) }
                .onSuccess { created ->
                    val cur = (douyinFolders as? Load.Ready)?.value.orEmpty()
                    douyinFolders = Load.Ready(listOf(created) + cur)
                    showToast("已新建抖音收藏夹「${created.name}」")
                    onCreated()
                }
                .onFailure(::showError)
        }
    }

    fun putVideoInDouyinFolder(videoId: String, folder: DouyinFolder, onDone: () -> Unit = {}) {
        val c = client ?: return
        if (videoId.isBlank()) return
        viewModelScope.launch {
            runCatching { c.putInDouyinFolder(videoId, folder) }
                .onSuccess {
                    playback.session?.let { s ->
                        if (s.id == videoId) {
                            playback.updateActions(s.actions.copy(collected = true))
                        }
                    }
                    showToast("已收藏到「${folder.name}」")
                    onDone()
                }
                .onFailure(::showError)
        }
    }

    fun openDouyinChat(chat: DouyinChat) {
        pauseInlineShortFeed()
        loadDouyinEmojis()
        overlays.add(OverlayRoute.DouyinChatDetail(chat))
    }

    fun loadDouyinEmojis() {
        val c = client ?: return
        if (douyinEmojis.isNotEmpty()) return
        viewModelScope.launch {
            runCatching { c.douyinEmojis() }.onSuccess { if (it.isNotEmpty()) douyinEmojis = it }
        }
    }

    fun loadDouyinComments(videoId: String) {
        val c = client ?: return
        loadDouyinEmojis()
        douyinComments = Load.Loading
        douyinCommentReplies.clear()
        viewModelScope.launch {
            douyinComments = runCatching { c.douyinComments(videoId) }.fold({ Load.Ready(it) }, { Load.Failed(errorOf(it)) })
        }
    }

    fun loadDouyinCommentReplies(videoId: String, commentId: String) {
        val c = client ?: return
        if (douyinCommentReplies[commentId] is Load.Loading) return
        douyinCommentReplies[commentId] = Load.Loading
        viewModelScope.launch {
            douyinCommentReplies[commentId] = runCatching { c.douyinCommentReplies(videoId, commentId) }
                .fold({ Load.Ready(it) }, { Load.Failed(errorOf(it)) })
        }
    }

    fun toggleDouyinCommentLike(videoId: String, comment: DouyinComment, isReply: Boolean = false, parentId: String = "") {
        val c = client ?: return
        if (!isSignedIn(Mode.DOUYIN)) {
            showToast("登录抖音后才能点赞评论")
            return
        }
        val nextLiked = !comment.liked
        val nextCount = (comment.likeCount + if (nextLiked) 1L else -1L).coerceAtLeast(0L)
        if (!isReply) {
            val cur = (douyinComments as? Load.Ready)?.value
            if (cur != null) {
                douyinComments = Load.Ready(cur.map { if (it.id == comment.id) it.copy(liked = nextLiked, likeCount = nextCount) else it })
            }
        } else if (parentId.isNotEmpty()) {
            val cur = (douyinCommentReplies[parentId] as? Load.Ready)?.value
            if (cur != null) {
                douyinCommentReplies[parentId] = Load.Ready(cur.map { if (it.id == comment.id) it.copy(liked = nextLiked, likeCount = nextCount) else it })
            }
        }
        viewModelScope.launch {
            runCatching { c.likeDouyinComment(videoId, comment.id, isReply, nextLiked) }
                .onFailure(::showError)
        }
    }

    fun markDouyinNotInterested(videoId: String) {
        val c = client ?: return
        if (videoId.isBlank()) return
        viewModelScope.launch {
            runCatching { c.douyinNotInterested(videoId) }
                .onSuccess {
                    showToast("已减少此类推荐")
                    shortStep(+1)
                }
                .onFailure(::showError)
        }
    }

    fun markDouyinWatchLater(videoId: String, on: Boolean = true) {
        val c = client ?: return
        if (videoId.isBlank()) return
        viewModelScope.launch {
            runCatching { c.douyinWatchLater(videoId, on) }
                .onSuccess { showToast(if (on) "已加入稍后再看" else "已移出稍后再看") }
                .onFailure(::showError)
        }
    }

    fun sendDouyinChatMessage(chat: DouyinChat, rawText: String, onSent: () -> Unit = {}) {
        val c = client ?: return
        val text = rawText.trim()
        if (text.isEmpty() || douyinChatSending) return
        douyinChatSending = true
        viewModelScope.launch {
            val res = runCatching { c.sendDouyinChatText(chat, text) }
            douyinChatSending = false
            res.onSuccess {
                val appended = DouyinChatMsg(mine = true, text = text, timeText = "刚刚")
                val updated = chat.copy(
                    lastText = text,
                    lastTime = "刚刚",
                    messages = chat.messages + appended,
                )
                // Update both open overlay and cached chat list
                val idx = overlays.indexOfLast { it is OverlayRoute.DouyinChatDetail && it.chat.id == chat.id }
                if (idx >= 0) overlays[idx] = OverlayRoute.DouyinChatDetail(updated)
                val list = (douyinChats as? Load.Ready)?.value
                if (list != null) {
                    douyinChats = Load.Ready(list.map { if (it.id == chat.id) updated else it })
                }
                onSent()
            }.onFailure(::showError)
        }
    }

    fun loadDouyinMe(force: Boolean = false) {
        val c = client ?: return
        if (!isSignedIn(Mode.DOUYIN)) return
        if (!force && douyinMe is Load.Ready) return
        douyinMe = Load.Loading
        viewModelScope.launch {
            val res = runCatching { c.douyinMe() }
            douyinMe = res.fold({ Load.Ready(it) }, { Load.Failed(errorOf(it)) })
            res.onSuccess { p ->
                douyinProfileTabs["me:myposts"] = DouyinProfileTabState(
                    items = p.posts,
                    nextCursor = p.nextCursor,
                    hasMore = p.nextCursor.isNotEmpty(),
                    initial = Load.Ready(Unit),
                )
            }
        }
    }

    fun loadDouyinProfileTab(cacheKey: String, secUid: String, tab: String, more: Boolean = false, force: Boolean = false) {
        val c = client ?: return
        val existing = douyinProfileTabs[cacheKey]
        if (!more && !force && existing != null && existing.initial is Load.Ready) return
        if (more && (existing == null || !existing.hasMore || existing.loadingMore)) return
        val cursor = if (more) existing?.nextCursor.orEmpty() else ""
        douyinProfileTabs[cacheKey] = if (more && existing != null) {
            existing.copy(loadingMore = true, moreError = null)
        } else {
            DouyinProfileTabState(initial = Load.Loading)
        }
        viewModelScope.launch {
            runCatching { c.douyinProfileTab(secUid, tab, cursor) }
                .onSuccess { page ->
                    val prev = if (more) douyinProfileTabs[cacheKey]?.items.orEmpty() else emptyList()
                    val merged = (prev + page.items).distinctBy { it.id }
                    douyinProfileTabs[cacheKey] = DouyinProfileTabState(
                        items = merged,
                        nextCursor = page.nextCursor,
                        hasMore = page.hasMore && page.nextCursor.isNotEmpty() && page.items.isNotEmpty(),
                        initial = Load.Ready(Unit),
                        loadingMore = false,
                    )
                }
                .onFailure { e ->
                    val err = errorOf(e)
                    douyinProfileTabs[cacheKey] = if (more && existing != null) {
                        existing.copy(loadingMore = false, moreError = err)
                    } else {
                        DouyinProfileTabState(initial = Load.Failed(err))
                    }
                }
        }
    }

    fun loadDouyinFolderVideos(folderId: String, more: Boolean = false, force: Boolean = false) {
        val c = client ?: return
        val cacheKey = "folder:$folderId"
        val existing = douyinProfileTabs[cacheKey]
        if (!more && !force && existing != null && existing.initial is Load.Ready) return
        if (more && (existing == null || !existing.hasMore || existing.loadingMore)) return
        val cursor = if (more) existing?.nextCursor.orEmpty() else ""
        douyinProfileTabs[cacheKey] = if (more && existing != null) {
            existing.copy(loadingMore = true, moreError = null)
        } else {
            DouyinProfileTabState(initial = Load.Loading)
        }
        viewModelScope.launch {
            runCatching { c.douyinFolderVideos(folderId, cursor) }
                .onSuccess { page ->
                    val prev = if (more) douyinProfileTabs[cacheKey]?.items.orEmpty() else emptyList()
                    val merged = (prev + page.items).distinctBy { it.id }
                    douyinProfileTabs[cacheKey] = DouyinProfileTabState(
                        items = merged,
                        nextCursor = page.nextCursor,
                        hasMore = page.hasMore && page.nextCursor.isNotEmpty() && page.items.isNotEmpty(),
                        initial = Load.Ready(Unit),
                        loadingMore = false,
                    )
                }
                .onFailure { e ->
                    val err = errorOf(e)
                    douyinProfileTabs[cacheKey] = if (more && existing != null) {
                        existing.copy(loadingMore = false, moreError = err)
                    } else {
                        DouyinProfileTabState(initial = Load.Failed(err))
                    }
                }
        }
    }

    fun loadDouyinSearchExtras(query: String) {
        val c = client ?: return
        val q = query.trim()
        if (q.isEmpty()) return
        douyinSearchUsers = Load.Loading
        douyinSearchLive = Load.Loading
        viewModelScope.launch {
            douyinSearchUsers = runCatching { c.douyinSearchUsers(q) }.fold({ Load.Ready(it) }, { Load.Failed(errorOf(it)) })
        }
        viewModelScope.launch {
            douyinSearchLive = runCatching { c.douyinSearchLive(q).items }.fold({ Load.Ready(it) }, { Load.Failed(errorOf(it)) })
        }
    }

    fun loadDouyinChats(force: Boolean = false, silent: Boolean = false) {
        val c = client ?: return
        if (!force && douyinChats is Load.Ready) return
        if (!silent) douyinChats = Load.Loading
        viewModelScope.launch {
            val res = runCatching { c.douyinChats() }
            res.onSuccess { freshList ->
                douyinChats = Load.Ready(freshList)
                // Also sync any currently open DouyinChatDetail overlay so new messages appear live!
                val openIdx = overlays.indexOfLast { it is OverlayRoute.DouyinChatDetail }
                if (openIdx >= 0) {
                    val cur = (overlays[openIdx] as OverlayRoute.DouyinChatDetail).chat
                    val updated = freshList.firstOrNull { it.id == cur.id }
                    if (updated != null && updated.messages.size >= cur.messages.size) {
                        overlays[openIdx] = OverlayRoute.DouyinChatDetail(updated)
                    }
                }
            }.onFailure { err ->
                if (!silent || douyinChats !is Load.Ready) {
                    douyinChats = Load.Failed(errorOf(err))
                }
            }
        }
    }

    fun loadDouyinShareFriends(force: Boolean = false) {
        val c = client ?: return
        if (!isSignedIn(Mode.DOUYIN)) return
        if (!force && douyinShareFriends is Load.Ready) return
        douyinShareFriends = Load.Loading
        viewModelScope.launch {
            douyinShareFriends = runCatching { c.douyinShareFriends() }.fold({ Load.Ready(it) }, { Load.Failed(errorOf(it)) })
        }
    }

    fun sendDouyinShare(videoId: String, target: DouyinShareFriend) {
        val c = client ?: return
        if (videoId.isBlank()) return
        viewModelScope.launch {
            runCatching { c.sendDouyinShare(videoId, target) }
                .onSuccess { showToast("已分享给 ${target.name}") }
                .onFailure(::showError)
        }
    }

    fun postDouyinComment(videoId: String, rawText: String, replyId: String = "", onPosted: () -> Unit = {}) {
        val c = client ?: return
        val text = rawText.trim()
        if (text.isEmpty() || commentPosting) return
        commentPosting = true
        viewModelScope.launch {
            val res = runCatching { c.postDouyinComment(videoId, text, replyId) }
            commentPosting = false
            res.onSuccess { newComment ->
                val cur = (comments as? Load.Ready)?.value.orEmpty()
                comments = Load.Ready(listOf(newComment) + cur)
                val dyCur = (douyinComments as? Load.Ready)?.value.orEmpty()
                douyinComments = Load.Ready(
                    listOf(
                        DouyinComment(
                            id = newComment.id,
                            author = newComment.author,
                            avatar = newComment.avatar,
                            text = newComment.text,
                            timeText = newComment.timeText,
                            likeCount = newComment.likeCount,
                            replyCount = newComment.replyCount,
                        ),
                    ) + dyCur,
                )
                showToast("评论已发送")
                onPosted()
            }.onFailure(::showError)
        }
    }

    fun openDouyinVideoById(videoId: String, title: String = "", cover: String = "") {
        val id = videoId.trim()
        if (id.isEmpty()) return
        val card = MediaCard(
            source = Mode.DOUYIN,
            id = id,
            title = title,
            cover = cover,
            isVertical = true,
        )
        openCard(card, listOf(card))
    }

    fun openDouyinProfile(secUid: String, authorName: String = "", avatarUrl: String = "", reload: Boolean = false) {
        val uid = secUid.trim()
        if (uid.isEmpty()) {
            showToast("暂无法获取该作者主页信息")
            return
        }
        val route = OverlayRoute.DouyinProfile(uid, authorName, avatarUrl)
        if (!reload && topOverlay != route) {
            pauseInlineShortFeed()
            overlays.add(route)
        }
        val c = client ?: return
        douyinProfile = Load.Loading
        viewModelScope.launch {
            val res = runCatching { c.douyinProfile(uid) }
            douyinProfile = res.fold({ Load.Ready(it) }, { Load.Failed(errorOf(it)) })
            res.onSuccess { p ->
                douyinProfileTabs["profile:$uid:posts"] = DouyinProfileTabState(
                    items = p.posts,
                    nextCursor = p.nextCursor,
                    hasMore = p.nextCursor.isNotEmpty(),
                    initial = Load.Ready(Unit),
                )
            }
        }
    }

    fun toggleDouyinProfileFollow(p: DouyinProfile) {
        val c = client ?: return
        val targetFollow = p.followStatus <= 0
        viewModelScope.launch {
            runCatching {
                c.interact(InteractRequest(Mode.DOUYIN, p.posts.firstOrNull()?.id.orEmpty(), InteractAction.FOLLOW, targetFollow, p.secUid))
            }.onSuccess { res ->
                val nextStatus = if (res.followed) 1 else 0
                douyinProfile = Load.Ready(p.copy(followStatus = nextStatus))
                showToast(if (res.followed) "已关注 ${p.name}" else "已取消关注")
            }.onFailure(::showError)
        }
    }

    fun selectTab(next: HomeTab) {
        if (next == HomeTab.SETTINGS && tab == HomeTab.SETTINGS) {
            settingsSubPage = null
        } else if (next != HomeTab.SETTINGS) {
            settingsSubPage = null
        }
        tab = next
        when (next) {
            HomeTab.HISTORY -> refreshHistory()
            HomeTab.FOLLOW -> prepareFollowTab()
            HomeTab.SETTINGS -> {
                viewModelScope.launch { refreshAuth() }
                viewModelScope.launch { refreshCompanion() }
                if (sources !is Load.Ready) refreshSources()
                if (presets.isEmpty()) viewModelScope.launch { loadPresets() }
            }
            HomeTab.BROWSE -> Unit
        }
    }

    fun openSearch() {
        if (topOverlay != OverlayRoute.Search) {
            overlays.add(OverlayRoute.Search)
        }
        if (search.suggest.hot.isEmpty()) loadSuggest()
    }

    fun setAppTheme(style: AppThemeStyle) {
        themeStyle = style
        themePrefs.edit().putString("style", style.id).apply()
        val wantOled = style == AppThemeStyle.OLED_BLACK
        if (settings.oledPureBlack != wantOled) {
            updateSettings { it.copy(oledPureBlack = wantOled) }
        }
    }

    fun isLocalFavorite(source: Mode, id: String): Boolean =
        localFavorites.any { it.card.source == source && it.card.id == id }

    fun toggleLocalFavorite(card: MediaCard) {
        val key = "${card.source.id}:${card.id}"
        val exists = localFavorites.any { it.key == key }
        localFavorites = if (exists) {
            localFavorites.filterNot { it.key == key }
        } else {
            listOf(LocalFavoriteEntry(card = card, savedAtMs = System.currentTimeMillis())) + localFavorites
        }
        favoritesStore.save(localFavorites)
        showToast(if (exists) "已移出本地收藏" else "已保存到本地收藏")
    }

    fun removeLocalFavorite(entry: LocalFavoriteEntry) {
        localFavorites = localFavorites.filterNot { it.key == entry.key }
        favoritesStore.save(localFavorites)
        showToast("已删除收藏")
    }

    fun exportLocalFavoritesJson(): String = LocalFavoritesCodec.encodeBackup(localFavorites)

    fun importLocalFavoritesJson(raw: String) {
        LocalFavoritesCodec.decodeBackup(raw)
            .onSuccess { incoming ->
                val (merged, added) = LocalFavoritesCodec.merge(localFavorites, incoming)
                localFavorites = merged
                favoritesStore.save(merged)
                showToast("已导入 $added 条新收藏（当前共 ${merged.size} 条）")
            }
            .onFailure {
                showToast("导入失败：${it.message ?: "文件格式无效"}", ToastLevel.ERROR)
            }
    }

    fun prepareFollowTab() {
        if (isLoginFreeMode(mode)) return
        val tabs = cloudFollowChannelsFor(mode)
        val ch = followChannelId?.takeIf { id -> tabs.any { it.first == id } } ?: tabs.firstOrNull()?.first
        followChannelId = ch
        if (ch != null && isSignedIn(mode)) {
            ensureFeed(mode, ch)
        }
    }

    fun selectFollowChannel(chId: String) {
        followChannelId = chId
        if (isSignedIn(mode)) {
            ensureFeed(mode, chId)
        }
    }

    fun refreshFollowFeed() {
        val ch = followChannelId ?: cloudFollowChannelsFor(mode).firstOrNull()?.first ?: return
        if (isSignedIn(mode)) {
            loadFeed(mode, ch, feeds[feedKey(mode, ch)]?.filter ?: emptyMap())
        }
    }

    fun openSettingsSubPage(page: SettingsSubPage?) {
        settingsSubPage = page
        if (page != null) tab = HomeTab.SETTINGS
        when (page) {
            SettingsSubPage.SOURCES -> {
                refreshSources()
                if (presets.isEmpty()) viewModelScope.launch { loadPresets() }
            }
            SettingsSubPage.ACCOUNTS -> viewModelScope.launch { refreshAuth() }
            SettingsSubPage.NETWORK -> viewModelScope.launch { refreshCompanion() }
            SettingsSubPage.UPDATE -> if (update is UpdateUi.Idle) checkUpdate(silent = false)
            else -> Unit
        }
    }

    fun onBack() {
        when {
            cast.pickerOpen || cast.remoteOpen -> closeCastSheets()
            webLogin != null -> closeWebLogin()
            qrLogin != null -> closeQrLogin()
            cookieImport != null -> closeCookieImport()
            proxyDialogOpen -> proxyDialogOpen = false
            companionSheetOpen -> {
                if (pairing != null) pairing = null else companionSheetOpen = false
            }
            modePickerOpen -> modePickerOpen = false
            overlays.isNotEmpty() -> popOverlay()
            tab == HomeTab.SETTINGS && settingsSubPage != null -> settingsSubPage = null
            tab == HomeTab.BROWSE && currentChannel()?.kind == ChannelKind.DISK && disk != null -> {
                if (!diskUp()) requestExit()
            }
            tab != HomeTab.BROWSE -> tab = HomeTab.BROWSE
            else -> requestExit()
        }
    }

    private fun requestExit() {
        val now = SystemClock.uptimeMillis()
        if (now - lastBackAt < 2_000) _exit.tryEmit(Unit) else showToast("再按一次返回退出 Versa")
        lastBackAt = now
    }

    fun popOverlay() {
        val top = overlays.removeLastOrNull() ?: return
        when (top) {
            OverlayRoute.Search -> Unit
            is OverlayRoute.LongPlayer -> {
                // Keep Ximalaya playing in background / mini bar when user navigates back.
                if (!playback.isAudioSession) closePlayerInternal()
            }
            OverlayRoute.ShortFeed -> closePlayerInternal()
            OverlayRoute.Reader -> closeReaderInternal()
            is OverlayRoute.DouyinProfile -> douyinProfile = null
            is OverlayRoute.DouyinChatDetail -> Unit
            is OverlayRoute.Detail -> {
                val prevDetail = overlays.lastOrNull { it is OverlayRoute.Detail } as? OverlayRoute.Detail
                if (prevDetail != null) {
                    detail = DetailUi(prevDetail.card)
                    fetchDetail(prevDetail.card)
                } else {
                    detail = null
                }
            }
        }
    }

    fun closeAudioAndPlayer() {
        overlays.removeAll { it is OverlayRoute.LongPlayer }
        closePlayerInternal()
    }

    fun reopenAudioPlayer() {
        if (playback.session != null && topOverlay !is OverlayRoute.LongPlayer) {
            overlays.add(OverlayRoute.LongPlayer(live = false))
        }
    }

    private fun closePlayerInternal() {
        resolveJob?.cancel()
        routePrefetchJob?.cancel()
        relatedWorksJob?.cancel()
        playerDetailJob?.cancel()
        playback.close()
        playbackQueue = null
        liveList = null
        comments = null
        relatedWorks = null
        relatedWorksForId = null
        playerDetail = null
        playerDetailForKey = null
        playOrigin = null
        prefetched.clear()
        readyRouteIds = emptySet()
        triedRouteIds.clear()
        lastRequestedStartSec = 0
        refreshHistory()
    }

    // ---------------------------------------------------------------- events

    private fun onEvent(event: CoreEvent) {
        when (event) {
            is CoreEvent.RemoteSearch -> {
                overlays.clear()
                setSearchText(event.query.trim())
                openSearch()
                submitSearch(event.query, event.mode == "all")
            }
            is CoreEvent.RemoteOpen -> {
                openCard(
                    MediaCard(
                        source = event.source,
                        id = event.id,
                        isLive = event.source == Mode.LIVE,
                        extra = buildJsonObject { if (event.url.isNotEmpty()) put("url", event.url) },
                    ),
                )
            }
            is CoreEvent.SourceAdded -> {
                showToast("已添加片源：${event.name.ifEmpty { event.kind }}")
                refreshSources()
                invalidateMode(Mode.TVBOX)
                if (mode == Mode.TVBOX) loadChannels(Mode.TVBOX)
            }
            is CoreEvent.ProxyUpdated -> showToast(if (event.proxyUrl.isEmpty()) "已关闭代理" else "代理已更新：${event.proxyUrl}")
            is CoreEvent.Handoff -> {
                showToast("已从电脑接力：${event.card.title}")
                if (event.card.isLive || event.card.source == Mode.LIVE) {
                    val candidates = feeds.values.flatMap { it.load.valueOrNull?.items.orEmpty() }.filter { it.source == event.card.source }
                    liveList = liveListFor(event.card, candidates)
                }
                val req = PlayRequest(event.card.source, event.card.id, episodeIndex = event.episode, extra = event.card.extra)
                playOrigin = event.card
                openLongPlayer(req, live = event.card.isLive || event.card.source == Mode.LIVE, startAtSec = event.positionSec)
            }
            is CoreEvent.CompanionChanged -> companion = companion.copy(paired = event.paired, online = event.online, peerName = event.peerName)
            is CoreEvent.AuthUpdated -> {
                modes = modes.map { if (it.id == event.mode) it.copy(signedIn = event.signedIn, needsLogin = !event.signedIn && it.needsLogin) else it }
                if (event.signedIn) showToast("${event.mode.fallbackLabel} 已登录 ${event.account}")
                if (qrLogin?.mode == event.mode && event.signedIn) closeQrLogin()
                viewModelScope.launch { refreshAuth() }
                invalidateMode(event.mode)
                if (event.signedIn && event.mode == mode && tab == HomeTab.FOLLOW) {
                    prepareFollowTab()
                }
            }
            is CoreEvent.Toast -> showToast(event.message, event.level)
            is CoreEvent.CastState -> onCastStateEvent(event.status)
            is CoreEvent.RemoteKeyPressed, is CoreEvent.Unknown -> Unit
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
        showToast(detail?.message ?: e.message ?: "出错了", ToastLevel.ERROR)
    }

    private fun errorOf(e: Throwable): ErrorDetail =
        (e as? CoreException)?.detail ?: ErrorDetail(code = "io", message = e.message ?: "网络错误", action = ErrorAction.RETRY)

    // ---------------------------------------------------------------- modes & feeds

    private suspend fun loadModes() {
        val c = client ?: return
        runCatching { c.modes() }.onSuccess { list -> if (list.isNotEmpty()) modes = list }
    }

    val hiddenModes: Set<Mode> get() = settings.hiddenModes.toSet()

    fun modeInfo(m: Mode = mode): ModeInfo {
        val base = modes.firstOrNull { it.id == m } ?: ModeInfo(m)
        return if (m == Mode.TVBOX) base.copy(label = "TVbox", accentColor = "") else base
    }

    fun chooseMode(m: Mode) {
        if (modes.none { it.id == m } || m in hiddenModes) return
        modePrefs.edit().putString("lastMode", m.id).apply()
        modePickerOpen = false
        selectMode(m)
    }

    fun selectMode(m: Mode) {
        if (m != mode) {
            searchJob?.cancel()
            suggestJob?.cancel()
            search = search.copy(suggest = SuggestResponse(), submission = null)
        }
        if (m != mode || channels !is Load.Ready) {
            mode = m
            channelId = null
            followChannelId = cloudFollowChannelsFor(m).firstOrNull()?.first
            loadChannels(m)
        }
        if (tab == HomeTab.FOLLOW) {
            prepareFollowTab()
        } else {
            tab = HomeTab.BROWSE
        }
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
                val initial = when (m) {
                    Mode.LIVE -> list.firstOrNull { it.id == "rec_bili" }
                        ?: list.firstOrNull { it.id == "rec_dy" }
                        ?: list.firstOrNull()
                    Mode.DOUYIN -> list.firstOrNull { it.id == "recommend" }
                        ?: list.firstOrNull()
                    else -> list.firstOrNull()
                }
                initial?.let { selectChannel(it, showFeed = false) }
            }
        }
    }

    fun currentChannel(): ChannelTab? = channels.valueOrNull?.firstOrNull { it.id == channelId }

    fun selectChannel(tabItem: ChannelTab, showFeed: Boolean = true) {
        channelId = tabItem.id
        if (showFeed) tab = HomeTab.BROWSE
        when (tabItem.kind) {
            ChannelKind.SOURCES -> {
                refreshSources()
                if (presets.isEmpty()) viewModelScope.launch { loadPresets() }
            }
            ChannelKind.DISK -> refreshSources()
            ChannelKind.LIVE -> if (mode == Mode.TVBOX) refreshLiveGroups() else ensureFeed(mode, tabItem.id)
            else -> ensureFeed(mode, tabItem.id)
        }
    }

    fun openTvboxSources() {
        overlays.clear()
        if (mode != Mode.TVBOX) selectMode(Mode.TVBOX) else tab = HomeTab.BROWSE
        val srcTab = channels.valueOrNull?.firstOrNull { it.kind == ChannelKind.SOURCES }
        if (srcTab != null) selectChannel(srcTab)
    }

    fun feedKey(m: Mode, channel: String) = "${m.id}/$channel"

    private fun ensureFeed(m: Mode, channel: String) {
        val key = feedKey(m, channel)
        val st = feeds[key]
        if (st == null || st.load is Load.Failed || (m == Mode.HONGGUO && channel == "track")) {
            loadFeed(m, channel, st?.filter ?: emptyMap())
        }
    }

    fun reloadFeed() {
        val ch = channelId ?: return
        val tabItem = currentChannel()
        when (tabItem?.kind) {
            ChannelKind.SOURCES -> refreshSources()
            ChannelKind.DISK -> if (disk != null) listDisk() else refreshSources()
            ChannelKind.LIVE -> if (mode == Mode.TVBOX) refreshLiveGroups() else loadFeed(mode, ch, feeds[feedKey(mode, ch)]?.filter ?: emptyMap())
            else -> loadFeed(mode, ch, feeds[feedKey(mode, ch)]?.filter ?: emptyMap())
        }
    }

    fun setFilter(key: String, value: String) {
        val ch = channelId ?: return
        val old = feeds[feedKey(mode, ch)]?.filter ?: emptyMap()
        loadFeed(mode, ch, old + (key to value))
    }

    private fun loadFeed(m: Mode, channel: String, filter: Map<String, String>) {
        val c = client ?: return
        val key = feedKey(m, channel)
        val pending = FeedState(Load.Loading, filter)
        if (feeds[key] == pending) return
        feeds[key] = pending
        viewModelScope.launch {
            val r = runCatching { c.feed(m, channel, "", filter) }
            if (feeds[key] === pending) {
                feeds[key] = FeedState(r.fold({ Load.Ready(it) }, { Load.Failed(errorOf(it)) }), filter)
            }
        }
    }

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
            val merged = if (next == null) pageNow else pageNow.copy(
                items = pageNow.items + next.items,
                nextCursor = next.nextCursor,
                hasMore = next.hasMore,
            )
            feeds[key] = st.copy(load = Load.Ready(merged))
            playbackQueue?.let { q -> if (q.feedKey == key && next != null) playbackQueue = q.append(next.items) }
        }
    }

    private fun invalidateMode(m: Mode) {
        feeds.keys.filter { it.startsWith("${m.id}/") }.forEach(feeds::remove)
        if (m == mode && tab == HomeTab.BROWSE) channelId?.let { ensureFeed(m, it) }
    }

    private fun invalidateAllModes() {
        feeds.clear()
        if (tab == HomeTab.BROWSE) channelId?.let { ensureFeed(mode, it) }
    }

    // ---------------------------------------------------------------- opening media

    fun openCard(card: MediaCard, list: List<MediaCard> = listOf(card), feedKey: String? = null) {
        if (card.reservationOnly()) {
            showToast("这部短剧还未上线")
            return
        }
        when (openActionFor(card)) {
            OpenAction.DETAIL -> openDetail(card)
            OpenAction.LONG_PLAYER -> {
                val cards = list.filter { openActionFor(it) == OpenAction.LONG_PLAYER }.ifEmpty { listOf(card) }
                playbackQueue = PlaybackQueue(cards, cards.indexOf(card).coerceAtLeast(0), feedKey)
                playOrigin = card
                openLongPlayer(requestFor(card), live = false)
            }
            OpenAction.LIVE_PLAYER -> {
                liveList = liveListFor(card, list)
                playOrigin = card
                openLongPlayer(requestFor(card), live = true)
            }
            OpenAction.SHORT_FEED -> {
                val cards = list.filterNot { it.reservationOnly() }.ifEmpty { listOf(card) }
                playbackQueue = PlaybackQueue(cards, cards.indexOf(card).coerceAtLeast(0), feedKey)
                if (topOverlay != OverlayRoute.ShortFeed) overlays.add(OverlayRoute.ShortFeed)
                playQueuedCard()
            }
        }
    }

    /**
     * Powers native Douyin / TikTok immersive homepage playback right inside the Browse tab
     * without pushing a separate overlay. Reuses the existing playbackQueue if already active
     * for this feedKey, and starts playing the first playable card automatically.
     */
    fun ensureInlineShortFeed(items: List<MediaCard>, feedKey: String) {
        val playable = items.filterNot { it.reservationOnly() || it.isLive }
        if (playable.isEmpty()) return
        val existing = playbackQueue
        if (existing != null && existing.feedKey == feedKey) {
            if (playback.session == null && !playback.switching) {
                playQueuedCard()
            } else if (!playback.isPlaying && topOverlay == null) {
                playback.playWhenReady(true)
            }
            return
        }
        playbackQueue = PlaybackQueue(playable, 0, feedKey)
        playQueuedCard()
    }

    /** Pauses embedded homepage short-video playback when user navigates to another tab or mode. */
    fun pauseInlineShortFeed() {
        if (topOverlay == null && !playback.isAudioSession) {
            playback.playWhenReady(false)
        }
    }

    private fun requestFor(card: MediaCard) = PlayRequest(card.source, card.id, episodeIndex = card.episodeIndex, extra = card.extra)

    fun openDetail(card: MediaCard) {
        detail = DetailUi(card)
        overlays.add(OverlayRoute.Detail(card))
        fetchDetail(card)
    }

    private fun fetchDetail(card: MediaCard) {
        val c = client ?: return
        viewModelScope.launch {
            val r = runCatching { c.detail(card) }
            val d = detail ?: return@launch
            if (d.card != card) return@launch
            detail = r.fold(
                { det ->
                    d.copy(
                        load = Load.Ready(det),
                        routeId = det.resumeRouteId.ifEmpty { det.routes.firstOrNull()?.id.orEmpty() },
                    )
                },
                { d.copy(load = Load.Failed(errorOf(it))) },
            )
        }
    }

    fun selectRoute(routeId: String) { detail = detail?.copy(routeId = routeId, group = 0) }
    fun selectEpisodeGroup(group: Int) { detail = detail?.copy(group = group) }

    fun playFromDetail(episodeIndex: Int, resume: Boolean) {
        val d = detail ?: return
        val det = d.load.valueOrNull ?: return
        val route = det.routes.firstOrNull { it.id == d.routeId } ?: det.routes.firstOrNull()
        val ep = route?.episodes?.firstOrNull { it.index == episodeIndex }
        val card = det.card ?: d.card
        if (card.source == Mode.FANQIE) {
            openReader(card, if (resume) "" else ep?.id.orEmpty())
            return
        }
        playOrigin = card
        val req = PlayRequest(
            source = card.source,
            id = card.id,
            routeId = route?.id.orEmpty(),
            episodeIndex = episodeIndex,
            episodeId = ep?.id.orEmpty(),
            extra = card.extra,
        )
        openLongPlayer(req, live = card.isLive, startAtSec = if (resume) det.resumePositionSec else 0)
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
                    detail = detail?.copy(load = Load.Ready(det.copy(collected = a.collected, followed = a.followed)))
                    if (card.source == Mode.FANQIE || card.source == Mode.XIMALAYA) invalidateMode(card.source)
                    showToast(actionToast(card.source, action, a))
                }
                .onFailure(::showError)
        }
    }

    fun openLongPlayer(request: PlayRequest, live: Boolean, startAtSec: Int? = null) {
        if (topOverlay !is OverlayRoute.LongPlayer) {
            overlays.add(OverlayRoute.LongPlayer(live))
        }
        resolve(request, startAtSec)
    }

    private fun resolve(request: PlayRequest, startAtSec: Int? = null) {
        val c = client ?: return
        resolveJob?.cancel()
        lastRequestedStartSec = startAtSec ?: 0
        if (request.routeId.isNotEmpty()) triedRouteIds.add(request.routeId)
        resolveJob = viewModelScope.launch {
            val k = keyOf(request)
            val ts = prefetchedAt.remove(k) ?: 0L
            val rawCached = prefetched.remove(k)
            val cached = if (rawCached != null && SystemClock.elapsedRealtime() - ts < 90_000L) rawCached else null
            val r = if (cached != null) Result.success(cached) else runCatching { c.play(request) }
            ensureActive()
            r.onSuccess { s ->
                val inShortFeed = topOverlay == OverlayRoute.ShortFeed || inlineShortFeedActive
                if (topOverlay is OverlayRoute.LongPlayer || inShortFeed || playback.isAudioSession) {
                    val forwardToCast = shouldAutoForwardSessionToCast(cast.status, s)
                    playback.open(s, request, startAtSec, playOrigin, autoPlay = !forwardToCast)
                    if (forwardToCast) {
                        cast.status.device?.let { dev ->
                            startSessionCast(dev, s, startAtSec ?: 0)
                        }
                    }
                    if (inShortFeed) {
                        comments = null
                        if (relatedWorksForId != s.id) {
                            relatedWorksJob?.cancel()
                            relatedWorks = null
                            relatedWorksForId = null
                        }
                        if (s.source == Mode.HONGGUO && relatedWorksForId != s.id) loadRelatedWorks()
                        prefetchNext()
                    } else if (topOverlay is OverlayRoute.LongPlayer && !s.isLive) {
                        ensurePlayerDetail(s)
                        if (s.source == Mode.TVBOX && s.routes.size > 1) {
                            s.routes.firstOrNull { it.active }?.let { triedRouteIds.add(it.id) }
                            prefetchAlternateRoutes(request, s)
                        }
                    }
                }
            }.onFailure { e ->
                showError(e)
                playback.failSwitch(errorOf(e).message)
                if (playback.session == null && (topOverlay is OverlayRoute.LongPlayer || topOverlay == OverlayRoute.ShortFeed)) {
                    popOverlay()
                }
            }
        }
    }

    /**
     * Silently pre-resolves alternate TVbox routes for the current episode in the background
     * so switching sources on stall/buffering is near-instant and preserves episode & timestamp.
     */
    private fun prefetchAlternateRoutes(currentReq: PlayRequest, session: PlaySession) {
        val c = client ?: return
        val alts = session.routes.filter { !it.active }.take(6)
        if (alts.isEmpty()) return
        routePrefetchJob?.cancel()
        readyRouteIds = emptySet()
        routePrefetchJob = viewModelScope.launch {
            delay(600) // Let active stream start first before background preloading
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
        val posSec = if (s?.isLive == true) {
            null
        } else {
            val livePos = (playback.positionMs() / 1000).toInt()
            if (livePos > 0) livePos else lastRequestedStartSec
        }
        val targetName = s?.routes?.firstOrNull { it.id == id }?.name.orEmpty()
        if (targetName.isNotEmpty() && posSec != null) {
            showToast("切换至「$targetName」（第 ${curEp + 1} 集 · ${formatTime(posSec.toLong())}）")
        }
        resolve(r.copy(routeId = id, episodeIndex = curEp, episodeId = ""), posSec)
    }

    /**
     * Picks the best alternate route (preferring silently pre-warmed untried routes first)
     * and switches seamlessly while preserving the exact episode index and playback timestamp.
     */
    fun switchToNextAvailableRoute(): Boolean {
        val s = playback.session ?: return false
        if (s.routes.size <= 1) return false
        val activeId = s.routes.firstOrNull { it.active }?.id ?: playback.request?.routeId.orEmpty()
        val candidates = s.routes.filter { it.id != activeId }
        if (candidates.isEmpty()) return false
        val next = candidates.firstOrNull { it.id in readyRouteIds && it.id !in triedRouteIds }
            ?: candidates.firstOrNull { it.id !in triedRouteIds }
            ?: run {
                triedRouteIds.clear()
                if (activeId.isNotEmpty()) triedRouteIds.add(activeId)
                candidates.firstOrNull { it.id in readyRouteIds } ?: candidates.first()
            }
        switchRoute(next.id)
        return true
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

    fun episodeStep(delta: Int) {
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
        when {
            topOverlay == OverlayRoute.ShortFeed || inlineShortFeedActive -> shortStep(+1)
            settings.autoplayNext && s.episodes.any { it.index > s.currentEpisodeIndex } -> episodeStep(+1)
            settings.autoplayNext && s.nextCard != null -> s.nextCard.let {
                playOrigin = it
                openLongPlayer(requestFor(it), live = it.isLive)
            }
        }
    }

    // --- vertical short feed ---

    private fun playQueuedCard() {
        val q = playbackQueue ?: return
        playOrigin = q.current
        playback.prepareSwitch(q.current)
        resolve(queuedRequestFor(q.current))
    }

    private fun queuedRequestFor(card: MediaCard): PlayRequest {
        val now = playback.request
        return requestFor(card).copy(quality = now?.quality?.takeIf { now.source == card.source }.orEmpty())
    }

    fun shortStep(delta: Int) {
        val s = playback.session
        if (s != null && s.episodes.size > 1) {
            episodeStep(delta)
            return
        }
        stepQueue(delta)
    }

    fun stepQueue(delta: Int) {
        val now = playbackQueue ?: return
        val q = now.step(delta)
        if (q != null) {
            playbackQueue = q
            playQueuedCard()
        }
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

    private fun prefetchNext() {
        val q = playbackQueue ?: return
        val c = client ?: return
        // Pre-resolve AND warm the first 512 KB of the next 2 short videos so swiping plays near-instantly!
        listOf(1, 2).forEach { offset ->
            val next = q.cards.getOrNull(q.index + offset) ?: return@forEach
            val req = queuedRequestFor(next)
            val key = keyOf(req)
            if (prefetched.containsKey(key)) return@forEach
            viewModelScope.launch(Dispatchers.IO) {
                val session = runCatching { c.play(req) }.getOrNull() ?: return@launch
                if (prefetched.size >= 8) {
                    val oldestKey = prefetchedAt.minByOrNull { it.value }?.key
                    if (oldestKey != null) {
                        prefetched.remove(oldestKey)
                        prefetchedAt.remove(oldestKey)
                    }
                }
                prefetched[key] = session
                prefetchedAt[key] = SystemClock.elapsedRealtime()
                val url = session.streamUrl
                if (url.isNotBlank() && !session.isLive) {
                    runCatching {
                        val warmReq = okhttp3.Request.Builder()
                            .url(url)
                            .header("Range", "bytes=0-524287")
                            .build()
                        c.http.newCall(warmReq).execute().use { resp ->
                            resp.body?.byteStream()?.use { stream ->
                                val buf = ByteArray(16 * 1024)
                                var left = 524_288
                                while (left > 0) {
                                    val n = stream.read(buf, 0, minOf(buf.size, left))
                                    if (n <= 0) break
                                    left -= n
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    fun playFromPlayerRecommendation(card: MediaCard) {
        if (card.reservationOnly()) {
            showToast("这部内容还未上线")
            return
        }
        playOrigin = card
        playerDetail = null
        playerDetailForKey = null
        playback.prepareSwitch(card)
        resolve(requestFor(card))
    }

    private fun ensurePlayerDetail(s: PlaySession) {
        val key = "${s.source.id}:${s.id}"
        if (playerDetailForKey == key && playerDetail != null) return
        val cachedDet = detail?.load?.valueOrNull
        val cachedCard = cachedDet?.card ?: detail?.card
        if (cachedDet != null && cachedCard?.source == s.source && cachedCard.id == s.id) {
            playerDetailForKey = key
            playerDetail = cachedDet
            return
        }
        val c = client ?: return
        playerDetailJob?.cancel()
        playerDetailForKey = key
        playerDetail = null
        playerDetailJob = viewModelScope.launch {
            val seedCard = playOrigin?.takeIf { it.source == s.source && it.id == s.id }
                ?: MediaCard(source = s.source, id = s.id, title = s.title, cover = s.cover)
            val det = runCatching { c.detail(seedCard) }.getOrNull()
            ensureActive()
            if (playerDetailForKey == key) {
                playerDetail = det
            }
        }
    }

    fun loadComments() {
        val s = playback.session ?: return
        val c = client ?: return
        comments = Load.Loading
        viewModelScope.launch {
            comments = runCatching { c.comments(s.source, s.id) }.fold({ Load.Ready(it.items) }, { Load.Failed(errorOf(it)) })
        }
    }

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

    fun playRelatedCard(card: MediaCard) {
        if (card.reservationOnly()) {
            showToast("这部短剧还未上线")
            return
        }
        val existing = playbackQueue?.cards.orEmpty()
        val idx = existing.indexOfFirst { it.source == card.source && it.id == card.id }
        playbackQueue = if (idx >= 0) playbackQueue?.copy(index = idx) else PlaybackQueue(listOf(card), 0, null)
        playOrigin = card
        relatedWorksJob?.cancel()
        relatedWorks = null
        relatedWorksForId = null
        comments = null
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
        val authorId = playbackQueue?.current?.takeIf { it.id == s.id }?.authorId ?: playOrigin?.authorId.orEmpty()
        viewModelScope.launch {
            runCatching { c.interact(InteractRequest(s.source, s.id, action, target, authorId)) }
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
                    if (s.source == Mode.XIMALAYA && action == InteractAction.COLLECT) invalidateMode(Mode.XIMALAYA)
                    showToast(actionToast(s.source, action, a))
                }
                .onFailure(::showError)
        }
    }

    private fun actionToast(source: Mode, action: InteractAction, a: PlayActions) = when (action) {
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

    fun liveStep(delta: Int) {
        val l = liveList ?: return
        val i = l.step(delta) ?: return showToast("没有其他直播频道可切换")
        val card = l.flat[i]
        showToast("${i + 1}/${l.flat.size}  " + listOf(card.author, card.title).filter { it.isNotEmpty() }.joinToString(" · "))
        playLiveChannel(i)
    }

    fun playTvboxLive(groups: List<LiveGroup>, groupIndex: Int, channelIndex: Int) {
        val asCards = groups.map { g ->
            g.name to g.channels.map { ch ->
                MediaCard(source = Mode.TVBOX, id = ch.id, title = ch.name, cover = ch.logo, isLive = true)
            }
        }
        val flatIndex = asCards.take(groupIndex).sumOf { it.second.size } + channelIndex
        liveList = LiveList(asCards, flatIndex)
        playOrigin = asCards[groupIndex].second[channelIndex]
        openLongPlayer(requestFor(asCards[groupIndex].second[channelIndex]), live = true)
    }

    // ---------------------------------------------------------------- search

    private var suggestJob: Job? = null
    private var searchJob: Job? = null

    fun setSearchText(text: String) {
        search = search.copy(text = text)
        loadSuggest()
    }

    fun setSearchAllSources(all: Boolean) {
        search = search.copy(allSources = all)
        val q = search.text.trim().ifEmpty { search.submission?.query.orEmpty() }
        if (q.isNotEmpty() && search.submission != null) submitSearch(q, all)
    }

    private fun loadSuggest() {
        val c = client ?: return
        val q = search.text
        val currentMode = mode
        suggestJob?.cancel()
        suggestJob = viewModelScope.launch {
            delay(220)
            runCatching { c.suggest(q, currentMode) }.onSuccess {
                ensureActive()
                search = search.withSuggest(it)
            }
        }
    }

    fun submitSearch(query: String, allSources: Boolean = search.allSources) {
        val q = query.trim()
        if (q.isEmpty()) return
        search = search.copy(text = q, allSources = allSources)
        if (!allSources && mode == Mode.DOUYIN) loadDouyinSearchExtras(q)
        runSearch(SearchSubmission(q, if (allSources) null else mode))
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

    fun deleteRecent(query: String = "") {
        val c = client ?: return
        viewModelScope.launch {
            runCatching { c.deleteRecent(query) }.onSuccess { loadSuggest() }.onFailure(::showError)
        }
    }

    // ---------------------------------------------------------------- history

    fun refreshHistory() {
        val c = client ?: return
        viewModelScope.launch {
            history = runCatching { c.history() }.fold({ Load.Ready(it) }, { Load.Failed(errorOf(it)) })
        }
    }

    fun deleteHistory(card: MediaCard) {
        val c = client ?: return
        viewModelScope.launch {
            runCatching { c.deleteHistory(card.source, card.id) }
                .onSuccess {
                    history = history.valueOrNull?.let { list -> Load.Ready(list.filterNot { it.source == card.source && it.id == card.id }) } ?: history
                    showToast("已删除「${card.title}」")
                }
                .onFailure(::showError)
        }
    }

    fun clearAllHistory() {
        val c = client ?: return
        viewModelScope.launch {
            runCatching { c.clearHistory() }
                .onSuccess {
                    history = Load.Ready(emptyList())
                    showToast("已清空观看记录")
                }
                .onFailure(::showError)
        }
    }

    // ---------------------------------------------------------------- settings & auth

    fun updateSettings(transform: (TvSettings) -> TvSettings) {
        val c = client ?: return
        val prev = settings
        val next = transform(prev)
        settings = next
        viewModelScope.launch {
            runCatching { c.saveSettings(next) }
                .onSuccess {
                    settings = it
                    playback.danmaku.density = it.danmakuDensity
                }
                .onFailure {
                    if (settings == next) settings = prev
                    showError(it)
                }
        }
    }

    fun saveProxy(rawProxy: String) {
        val trimmed = rawProxy.trim()
        updateSettings { it.copy(proxyUrl = trimmed) }
        proxyDialogOpen = false
        showToast(if (trimmed.isEmpty()) "已切换为跟随系统网络" else "代理已保存")
    }

    fun toggleModeVisibility(target: Mode) {
        val res = toggleModeVisibility(settings, mode, target)
        if (res.blockedLastVisible) {
            showToast("至少保留一个启用的平台", ToastLevel.WARN)
            return
        }
        updateSettings { res.settings }
        res.fallbackActiveMode?.let { nextMode ->
            modePrefs.edit().putString("lastMode", nextMode.id).apply()
            mode = nextMode
            channelId = null
            loadChannels(nextMode)
        }
    }

    private suspend fun refreshAuth() {
        val c = client ?: return
        runCatching { c.authStatus() }.onSuccess { auth = it }
    }

    fun isSignedIn(m: Mode = mode): Boolean = auth.modes[m.id]?.signedIn ?: modeInfo(m).signedIn
    fun accountName(m: Mode = mode): String = auth.modes[m.id]?.account.orEmpty()

    fun startLogin(m: Mode = mode, preferWeb: Boolean = true) {
        closeQrLogin()
        closeWebLogin()
        closeCookieImport()
        if (m == Mode.LIVE) {
            cookieImport = CookieImportUi(m)
            return
        }
        loginHubMode = m
    }

    fun closeLoginHub() {
        loginHubMode = null
    }

    fun openWebLogin(m: Mode, prefillPhone: String = "", smsFirst: Boolean = false) {
        val site = WebLoginSite.forMode(m)
        if (site == null) {
            startQrLogin(m)
            return
        }
        loginHubMode = null
        closeQrLogin()
        closeCookieImport()
        webLogin = WebLoginUi(site = site, prefillPhone = prefillPhone.trim(), smsFirst = smsFirst)
    }

    fun startQrLogin(m: Mode) {
        val c = client ?: return
        loginHubMode = null
        closeWebLogin()
        closeCookieImport()
        closeQrLogin()
        qrLogin = QrLoginUi(m)
        qrLoginJob = viewModelScope.launch {
            val start = runCatching { c.qrStart(m) }.getOrElse {
                if (it is CancellationException) throw it
                qrLogin = qrLogin?.copy(start = Load.Failed(errorOf(it)))
                return@launch
            }
            var code = start
            qrLogin = qrLogin?.copy(start = Load.Ready(code))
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
                qrLogin = qrLogin?.copy(start = Load.Ready(code), message = poll.message.ifEmpty { pollLabel(poll.status) }, retry = poll.dead)
                if (poll.done) {
                    showToast("${m.fallbackLabel} 登录成功 ${poll.account}")
                    refreshAuth()
                    loadModes()
                    invalidateMode(m)
                    closeQrLogin()
                    return@launch
                }
                if (poll.dead) return@launch
            }
            qrLogin = qrLogin?.copy(message = "二维码已过期", retry = true)
        }
    }

    private fun pollLabel(status: String) = when (status) {
        "scanned" -> "已扫码，请在对应 App 中确认"
        "waiting" -> "等待确认…"
        else -> status
    }

    fun closeQrLogin() {
        qrLoginJob?.cancel()
        qrLogin = null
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
            webLogin = current.copy(error = "尚未检测到登录态，请先在网页中完成登录后再点「完成登录」。")
            return
        }
        val m = current.site.mode
        webLogin = current.copy(importing = true, error = "")
        viewModelScope.launch {
            val result = runCatching {
                if (current.site.useCookieHeaderObject) {
                    val payload = CoreJson.encodeToString(
                        kotlinx.serialization.json.JsonObject.serializer(),
                        buildJsonObject { put("cookie", cookieHeader.orEmpty()) },
                    )
                    c.importAuthJson(m, payload)
                } else {
                    c.importAuth(m, cookies)
                }
            }.getOrElse {
                if (it is CancellationException) throw it
                webLogin = current.copy(importing = false, error = (it as? CoreException)?.detail?.message ?: "无法导入登录态，请重试。")
                return@launch
            }
            if (!result.signedIn) {
                webLogin = current.copy(importing = false, error = "登录状态未生效，请在网页中重新登录。")
                return@launch
            }
            webLogin = null
            auth = auth.copy(modes = auth.modes + (m.id to result))
            modes = modes.map { if (it.id == m) it.copy(signedIn = true, needsLogin = false) else it }
            showToast("${m.fallbackLabel} 登录成功")
            refreshAuth()
            loadModes()
            invalidateMode(m)
        }
    }

    fun openCookieImport(m: Mode) {
        loginHubMode = null
        closeQrLogin()
        closeWebLogin()
        cookieImport = CookieImportUi(m)
    }

    fun closeCookieImport() {
        if (cookieImport?.busy != true) cookieImport = null
    }

    fun submitCookieImport(rawInput: String, livePlatform: String = "huya") {
        val current = cookieImport ?: return
        val c = client ?: return
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            cookieImport = current.copy(error = "请先粘贴 Cookie 内容")
            return
        }
        cookieImport = current.copy(busy = true, error = "")
        viewModelScope.launch {
            val payload = when {
                current.mode == Mode.LIVE -> CoreJson.encodeToString(
                    kotlinx.serialization.json.JsonObject.serializer(),
                    buildJsonObject {
                        put("platform", livePlatform)
                        put("cookie", trimmed)
                    },
                )
                trimmed.startsWith("{") || trimmed.startsWith("[") -> trimmed
                else -> CoreJson.encodeToString(kotlinx.serialization.json.JsonPrimitive.serializer(), JsonPrimitive(trimmed))
            }
            val result = runCatching { c.importAuthJson(current.mode, payload) }.getOrElse {
                cookieImport = current.copy(busy = false, error = (it as? CoreException)?.detail?.message ?: it.message ?: "导入失败")
                return@launch
            }
            cookieImport = null
            auth = auth.copy(modes = auth.modes + (current.mode.id to result))
            showToast("${current.mode.fallbackLabel} 导入成功")
            refreshAuth()
            loadModes()
            invalidateMode(current.mode)
        }
    }

    fun logout(m: Mode) {
        val c = client ?: return
        viewModelScope.launch {
            runCatching { c.logout(m) }.onSuccess {
                showToast("已退出 ${m.fallbackLabel}")
                refreshAuth()
                loadModes()
                invalidateMode(m)
            }.onFailure(::showError)
        }
    }

    // ---------------------------------------------------------------- companion

    private suspend fun refreshCompanion() {
        val c = client ?: return
        runCatching { c.companionStatus() }.onSuccess { companion = it }
    }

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

    fun submitPairing(code: String) {
        val p = pairing ?: return
        val c = client ?: return
        val clean = code.filter { it.isDigit() }.take(6)
        if (clean.length != 6) {
            pairing = p.copy(code = clean, error = "请输入电脑端显示的 6 位数字配对码")
            return
        }
        pairing = p.copy(code = clean, busy = true, error = "")
        viewModelScope.launch {
            runCatching { c.pair(PairRequest(p.peer.host, p.peer.port, clean)) }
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
                        pairing = p.copy(code = "", busy = false, error = "配对码不正确，请核对电脑端 6 位数字")
                    }
                }
                .onFailure { pairing = p.copy(busy = false, error = errorOf(it).message) }
        }
    }

    fun syncCompanion() {
        val c = client ?: return
        viewModelScope.launch {
            runCatching { c.companionSync() }.onSuccess {
                showToast("已同步电脑端配置、登录与观看记录")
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
            runCatching { c.unpair() }.onSuccess {
                showToast("已解除桌面伴侣配对")
                refreshCompanion()
            }.onFailure(::showError)
        }
    }

    // ---------------------------------------------------------------- reader (Fanqie)

    fun openReader(book: MediaCard, itemId: String = "") {
        if (topOverlay != OverlayRoute.Reader) overlays.add(OverlayRoute.Reader)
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
        if (cast.active && cast.status.source == Mode.FANQIE) {
            cast.status.device?.let { dev -> castReaderChapterTo(dev, cast.fanqieMode, silent = true) }
        }
        if (ch.nextId.isEmpty()) return
        val c = client ?: return
        viewModelScope.launch {
            val next = runCatching { c.readChapter(book.id, ch.nextId) }.getOrNull()
            if (reader?.gen == gen) readerNext = next
        }
    }

    fun turnPage(delta: Int) {
        val r = reader ?: return
        when (r.chapter) {
            is Load.Ready -> _readerPages.tryEmit(delta)
            is Load.Failed -> loadChapter(r.book, "", atEnd = false)
            Load.Loading -> Unit
        }
    }

    fun turnChapter(delta: Int, atEnd: Boolean = delta < 0) {
        val r = reader ?: return
        val ch = r.chapter.valueOrNull ?: return
        val id = if (delta > 0) ch.nextId else ch.prevId
        if (id.isEmpty()) return showToast(if (delta > 0) "已经是最后一章了" else "已经是第一章了")
        loadChapter(r.book, id, atEnd)
    }

    fun readerContents() {
        val book = reader?.book ?: return
        popOverlay()
        if (detail?.card?.id != book.id) openDetail(book)
    }

    fun onReaderAt(paragraph: Int) {
        if (paragraph == readerAt) return
        readerAt = paragraph
        readerSaveJob?.cancel()
        readerSaveJob = viewModelScope.launch {
            delay(1_500)
            saveReading()
        }
        if (cast.active && cast.status.source == Mode.FANQIE && cast.status.mediaKind == "image") {
            castReaderSyncJob?.cancel()
            castReaderSyncJob = viewModelScope.launch {
                delay(450)
                cast.status.device?.let { dev -> castReaderChapterTo(dev, FanqieCastMode.PAGE_IMAGE, silent = true) }
            }
        }
    }

    private fun saveReading(): Job? {
        readerSaveJob?.cancel()
        val ch = reader?.chapter?.valueOrNull ?: return null
        val c = client ?: return null
        val p = ReadProgress(ch.bookId, ch.itemId, readerAt)
        return viewModelScope.launch { runCatching { c.saveReadProgress(p) } }
    }

    fun setReaderFont(sp: Int) {
        readerFontSp = sp.coerceIn(READER_FONT_MIN, READER_FONT_MAX)
        readerPrefs.edit().putInt("fontSp", readerFontSp).apply()
    }

    fun updateReaderLineHeight(value: Float) {
        readerLineHeight = value.coerceIn(1.4f, 2.3f)
        readerPrefs.edit().putFloat("lineHeight", readerLineHeight).apply()
    }

    fun updateReaderTheme(theme: ReaderTheme) {
        readerTheme = theme
        readerPrefs.edit().putString("theme", theme.name).apply()
    }

    private fun closeReaderInternal() {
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

    // ---------------------------------------------------------------- TVBox sources, presets, disks, live

    private suspend fun loadPresets() {
        val c = client ?: return
        runCatching { c.tvboxPresets() }.onSuccess { presets = it }
    }

    /**
     * On first launch (when TVBox has zero subscriptions), automatically bootstrap
     * built-in CineFlow + 全源聚合 immediately for instant playback, then silently
     * enrich with reachable remote built-in presets in the background.
     */
    private suspend fun autoImportDefaultSourcesIfNeeded() {
        val c = client ?: return
        val cur = runCatching { c.tvboxSources() }.getOrNull() ?: return
        sources = Load.Ready(cur)
        if (cur.subscriptions.isNotEmpty() || sourcePrefs.getBoolean("auto_imported_v1", false)) return
        sourcePrefs.edit().putBoolean("auto_imported_v1", true).apply()
        val list = presets.ifEmpty {
            runCatching { c.tvboxPresets() }.getOrDefault(emptyList()).also { presets = it }
        }
        if (list.isEmpty()) return

        // Phase 1: fast offline-ready built-in sources so home feed populates immediately.
        val fastPresets = list.filter { it.url.startsWith("builtin://", ignoreCase = true) }
            .sortedBy { if (it.url.equals("builtin://all-sources", ignoreCase = true)) 1 else 0 }
        var fastAdded = 0
        for (p in fastPresets) {
            runCatching { c.addSource(TvSourceInput(kind = "sub", name = p.name, url = p.url)) }
                .onSuccess { fastAdded++ }
        }
        if (fastAdded > 0) {
            refreshSources()
            invalidateMode(Mode.TVBOX)
            if (mode == Mode.TVBOX) loadChannels(Mode.TVBOX)
        }

        // Phase 2: asynchronously import remaining verified remote presets without blocking UI.
        viewModelScope.launch {
            importAllPresetsInternal(silent = true)
        }
    }

    fun importAllPresets() {
        if (batchImport.running) return
        viewModelScope.launch {
            importAllPresetsInternal(silent = false)
        }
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
            if (!silent) showToast("全部内置片源均已导入")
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
        try {
            val nonAggregate = pending.filterNot { it.url.equals("builtin://all-sources", ignoreCase = true) }
            val aggregate = pending.firstOrNull { it.url.equals("builtin://all-sources", ignoreCase = true) }

            nonAggregate.chunked(3).forEach { chunk ->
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
                        batchImport = batchImport.copy(
                            done = doneCount,
                            succeeded = okCount,
                            currentName = name,
                        )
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
            batchImport = BatchImportUi()
            refreshSources()
            invalidateMode(Mode.TVBOX)
            if (mode == Mode.TVBOX) loadChannels(Mode.TVBOX)
        }

        if (!silent) {
            showToast(
                if (okCount > 0) "已成功导入 $okCount 个片源，并开启「全源聚合」"
                else "当前网络下未能连上远程片源，请检查网络或手动添加",
            )
        } else if (okCount > 0) {
            showToast("已自动导入 $okCount 个精选影视片源")
        }
    }

    fun refreshSources() {
        val c = client ?: return
        viewModelScope.launch {
            sources = runCatching { c.tvboxSources() }.fold({ Load.Ready(it) }, { Load.Failed(errorOf(it)) })
        }
    }

    fun addSource(input: TvSourceInput, onDone: () -> Unit = {}) {
        val c = client ?: return
        if (addingSource) return
        addingSource = true
        viewModelScope.launch {
            runCatching { c.addSource(input) }
                .onSuccess { added ->
                    addingSource = false
                    showToast("已添加：${added.name.ifEmpty { input.name.ifEmpty { input.kind } }}")
                    refreshSources()
                    invalidateMode(Mode.TVBOX)
                    if (mode == Mode.TVBOX) loadChannels(Mode.TVBOX)
                    onDone()
                }
                .onFailure {
                    addingSource = false
                    showError(it)
                }
        }
    }

    fun activateSource(id: String) {
        val c = client ?: return
        viewModelScope.launch {
            runCatching { c.activateSource(id) }.onSuccess {
                showToast("已切换订阅源")
                refreshSources()
                invalidateMode(Mode.TVBOX)
                loadChannels(Mode.TVBOX)
            }.onFailure(::showError)
        }
    }

    fun deleteSource(id: String, kind: String) {
        val c = client ?: return
        viewModelScope.launch {
            runCatching { c.deleteSource(id, kind) }.onSuccess {
                showToast("已删除")
                refreshSources()
            }.onFailure(::showError)
        }
    }

    fun openDisk(sourceId: String, name: String) {
        disk = DiskUi(sourceId, name)
        listDisk()
    }

    fun diskEnter(entry: DiskEntry) {
        val d = disk ?: return
        if (entry.isDir) {
            disk = d.copy(path = d.path + entry.path, entries = Load.Loading)
            listDisk()
        } else if (entry.isVideo && entry.id.isNotEmpty()) {
            playOrigin = MediaCard(source = Mode.TVBOX, id = entry.id, title = entry.name, cover = entry.cover)
            openLongPlayer(PlayRequest(Mode.TVBOX, entry.id), live = false)
        }
    }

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
        viewModelScope.launch {
            val r = runCatching { c.diskList(d.sourceId, d.path.last()) }
            if (disk?.path == d.path) disk = disk?.copy(entries = r.fold({ Load.Ready(it) }, { Load.Failed(errorOf(it)) }))
        }
    }

    fun refreshLiveGroups() {
        val c = client ?: return
        viewModelScope.launch {
            liveGroups = runCatching { c.liveGroups() }.fold({ Load.Ready(it) }, { Load.Failed(errorOf(it)) })
        }
    }

    // ---------------------------------------------------------------- updates

    val hasAvailableUpdate: Boolean
        get() = update is UpdateUi.Found || update is UpdateUi.Ready

    fun checkUpdate(silent: Boolean = false) {
        val c = client ?: return
        if (update is UpdateUi.Checking || update is UpdateUi.Downloading || update is UpdateUi.Ready) return
        if (!silent) update = UpdateUi.Checking
        updateJob?.cancel()
        updateJob = viewModelScope.launch {
            runCatching { c.checkUpdate(Build.SUPPORTED_ABIS.toList()) }
                .onSuccess { res ->
                    val next = checked(res)
                    if (!silent || next is UpdateUi.Found) {
                        update = next
                    }
                    // Seamless update: silently pre-download & verify APK in the background
                    // so the user only taps once to confirm installation.
                    if (silent && next is UpdateUi.Found) {
                        downloadUpdate(autoInstall = false)
                    }
                }
                .onFailure { e ->
                    if (!silent) {
                        update = UpdateUi.Failed("检查失败：" + errorOf(e).message)
                    }
                }
        }
    }

    fun downloadUpdate(autoInstall: Boolean = true) {
        val c = client ?: return
        val u = update.release ?: return
        if (update is UpdateUi.Downloading) return
        update = UpdateUi.Downloading(u, 0, 0)
        updateJob?.cancel()
        updateJob = viewModelScope.launch {
            var d = runCatching { c.startUpdateDownload(u.asset) }
                .getOrElse {
                    update = if (autoInstall) UpdateUi.Failed("下载失败：" + errorOf(it).message, u) else UpdateUi.Found(u)
                    return@launch
                }
            while (true) {
                update = downloadStep(u, d)
                if (d.state != "downloading") break
                delay(500)
                d = runCatching { c.updateDownload() }
                    .getOrElse {
                        update = if (autoInstall) UpdateUi.Failed("下载失败：" + errorOf(it).message, u) else UpdateUi.Found(u)
                        return@launch
                    }
            }
            if (update is UpdateUi.Ready) {
                if (autoInstall) {
                    installUpdate()
                } else {
                    showToast("新版本 v${u.latest} 已后台下载就绪，前往「设置 → 软件更新」一键安装")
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
        if (!ApkInstall.openPermissionSettings(getApplication())) {
            showToast("请在系统设置 → 应用权限里允许 Versa 安装未知应用")
        }
    }

    // ---------------------------------------------------------------- LAN TV cast

    private suspend fun refreshCastStatus() {
        val c = client ?: return
        runCatching { c.castStatus() }.onSuccess { st ->
            cast = cast.copy(status = st)
            syncCastForegroundService(st)
        }
    }

    fun openCastPicker(fromReader: Boolean = false) {
        cast = cast.copy(
            pickerOpen = true,
            remoteOpen = false,
            fanqieCastingChapter = fromReader || (topOverlay == OverlayRoute.Reader && reader != null),
        )
        scanCastDevices()
    }

    fun openCastRemote() {
        if (cast.active) {
            cast = cast.copy(remoteOpen = true, pickerOpen = false)
        } else {
            openCastPicker()
        }
    }

    fun closeCastSheets() {
        cast = cast.copy(pickerOpen = false, remoteOpen = false)
    }

    fun setFanqieCastMode(mode: FanqieCastMode) {
        cast = cast.copy(fanqieMode = mode)
    }

    fun scanCastDevices() {
        val c = client ?: return
        castScanJob?.cancel()
        cast = cast.copy(scanning = true, scanError = "")
        castScanJob = viewModelScope.launch {
            val app = getApplication<Application>()
            val res = runCatching {
                CastNetworkHelper.withMulticastLock(app) {
                    val localIp = CastNetworkHelper.activeWifiIPv4(app)
                    c.castDevices(localIp)
                }
            }
            ensureActive()
            res.onSuccess { devs ->
                val activeDev = cast.status.device
                val merged = if (activeDev != null && devs.none { it.id == activeDev.id }) {
                    listOf(activeDev) + devs
                } else {
                    devs
                }
                cast = cast.copy(scanning = false, devices = merged, scanError = "")
            }.onFailure { e ->
                cast = cast.copy(scanning = false, scanError = "扫描失败：${errorOf(e).message}")
            }
        }
    }

    fun probeManualCastDevice(rawLocation: String) {
        val c = client ?: return
        val normalized = normalizeManualTvLocation(rawLocation)
        if (normalized.isEmpty()) return
        cast = cast.copy(busy = true)
        viewModelScope.launch {
            runCatching { c.castProbe(normalized) }
                .onSuccess { dev ->
                    val nextList = (listOf(dev) + cast.devices).distinctBy { it.id.ifBlank { it.controlUrl } }
                    cast = cast.copy(busy = false, devices = nextList)
                    castCurrentTo(dev)
                }
                .onFailure { e ->
                    cast = cast.copy(busy = false)
                    showError(e)
                }
        }
    }

    fun castCurrentTo(device: CastDevice) {
        if (cast.fanqieCastingChapter || (topOverlay == OverlayRoute.Reader && reader != null)) {
            castReaderChapterTo(device, cast.fanqieMode, silent = false)
            return
        }
        val session = playback.session
        if (session == null) {
            showToast("当前还没有可投屏的播放内容", ToastLevel.WARN)
            return
        }
        val posSec = if (session.isLive) 0 else (playback.positionMs() / 1000L).toInt().coerceAtLeast(0)
        startSessionCast(device, session, posSec)
    }

    private fun startSessionCast(device: CastDevice, session: PlaySession, positionSec: Int) {
        val c = client ?: return
        val app = getApplication<Application>()
        castOpJob?.cancel()
        cast = cast.copy(busy = true)
        // Pause local phone playback immediately so phone audio/CPU are completely free for other apps.
        playback.playWhenReady(false)
        castOpJob = viewModelScope.launch {
            val epTitle = session.episodes.firstOrNull { it.index == session.currentEpisodeIndex }?.title.orEmpty()
            val fullTitle = listOf(session.title.ifBlank { playOrigin?.title.orEmpty() }, epTitle)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
            val req = CastStartRequest(
                device = device,
                sessionId = session.sessionId,
                source = session.source,
                title = fullTitle.ifBlank { session.source.fallbackLabel },
                subtitle = session.subtitle.ifBlank { session.author },
                cover = session.cover,
                mediaKind = castMediaKindForMode(session.source),
                positionSec = positionSec,
                durationSec = session.durationSec,
                isLive = session.isLive,
                localIp = CastNetworkHelper.activeWifiIPv4(app),
            )
            runCatching { c.castStart(req) }
                .onSuccess { st ->
                    castAutoAdvancedKey = null
                    cast = cast.copy(status = st, busy = false, pickerOpen = false, remoteOpen = true)
                    syncCastForegroundService(st)
                    showToast("已投屏到 ${device.name.ifBlank { "电视" }} · 可自由切换其他软件")
                }
                .onFailure { e ->
                    cast = cast.copy(busy = false)
                    showError(e)
                }
        }
    }

    private fun castReaderChapterTo(device: CastDevice, mode: FanqieCastMode, silent: Boolean) {
        val c = client ?: return
        val r = reader ?: return
        val ch = r.chapter.valueOrNull
        if (ch == null) {
            if (!silent) showToast("章节尚未加载完成", ToastLevel.WARN)
            return
        }
        val app = getApplication<Application>()
        castOpJob?.cancel()
        cast = cast.copy(busy = !silent)
        castOpJob = viewModelScope.launch {
            val res = runCatching {
                val (bytes, ct, kind) = when (mode) {
                    FanqieCastMode.PAGE_IMAGE -> {
                        val jpg = withContext(Dispatchers.Default) {
                            FanqieCastExporter.renderChapterPageJpeg(r.book.title, ch, readerAt, readerTheme)
                        }
                        Triple(jpg, "image/jpeg", "image")
                    }
                    FanqieCastMode.TTS_AUDIO -> {
                        val wav = FanqieCastExporter.synthesizeChapterWav(app, ch, readerAt)
                        Triple(wav, "audio/wav", "audio")
                    }
                }
                val uploaded = c.uploadCastAsset(bytes, ct)
                val title = listOf(r.book.title.ifBlank { ch.bookTitle }, ch.title)
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
                c.castStart(
                    CastStartRequest(
                        device = device,
                        assetId = uploaded.assetId,
                        source = Mode.FANQIE,
                        title = title.ifBlank { "番茄小说" },
                        subtitle = if (mode == FanqieCastMode.TTS_AUDIO) "语音听书投屏" else "大字画面投屏",
                        mediaKind = kind,
                        localIp = CastNetworkHelper.activeWifiIPv4(app),
                    ),
                )
            }
            res.onSuccess { st ->
                castAutoAdvancedKey = null
                cast = cast.copy(status = st, busy = false, pickerOpen = false, remoteOpen = !silent)
                syncCastForegroundService(st)
                if (!silent) {
                    showToast("已将「${ch.title}」投屏到 ${device.name.ifBlank { "电视" }}")
                }
            }.onFailure { e ->
                cast = cast.copy(busy = false)
                showError(e)
            }
        }
    }

    fun castTogglePlayPause() {
        val c = client ?: return
        if (!cast.active) return
        val action = if (cast.isPlaying) "pause" else "resume"
        viewModelScope.launch {
            runCatching { c.castControl(CastControlRequest(action = action)) }
                .onSuccess { st ->
                    cast = cast.copy(status = st)
                    syncCastForegroundService(st)
                }
                .onFailure(::showError)
        }
    }

    fun castSeekTo(positionSec: Int) {
        val c = client ?: return
        if (!cast.active || cast.status.isLive) return
        val clamped = positionSec.coerceAtLeast(0)
        viewModelScope.launch {
            runCatching { c.castControl(CastControlRequest(action = "seek", positionSec = clamped)) }
                .onSuccess { st -> cast = cast.copy(status = st) }
                .onFailure(::showError)
        }
    }

    fun castSeekBy(deltaSec: Int) {
        if (!cast.active || cast.status.isLive) return
        val dur = cast.status.durationSec
        val target = (cast.status.positionSec + deltaSec).let { if (dur > 0) it.coerceIn(0, dur) else it.coerceAtLeast(0) }
        castSeekTo(target)
    }

    fun castSetVolume(volume: Int) {
        val c = client ?: return
        if (!cast.active) return
        val clamped = volume.coerceIn(0, 100)
        viewModelScope.launch {
            runCatching { c.castControl(CastControlRequest(action = "volume", volume = clamped)) }
                .onSuccess { st -> cast = cast.copy(status = st) }
                .onFailure(::showError)
        }
    }

    fun castToggleMute() {
        val c = client ?: return
        if (!cast.active) return
        val next = !cast.status.muted
        viewModelScope.launch {
            runCatching { c.castControl(CastControlRequest(action = "mute", muted = next)) }
                .onSuccess { st -> cast = cast.copy(status = st) }
                .onFailure(::showError)
        }
    }

    fun castStepEpisode(delta: Int) {
        val s = playback.session
        when {
            cast.status.source == Mode.FANQIE && reader != null -> turnChapter(delta, atEnd = false)
            s != null && s.episodes.size > 1 -> episodeStep(delta)
            playbackQueue != null -> shortStep(delta)
            else -> showToast("当前没有可切换的剧集")
        }
    }

    fun stopCast() {
        val c = client
        castOpJob?.cancel()
        castReaderSyncJob?.cancel()
        CastForegroundService.stop(getApplication())
        val prevName = cast.deviceName
        cast = cast.copy(status = CastStatus(), busy = false, remoteOpen = false)
        if (c == null) return
        viewModelScope.launch {
            runCatching { c.castStop() }
            showToast("已断开「$prevName」的投屏")
        }
    }

    private fun onCastStateEvent(st: CastStatus) {
        cast = cast.copy(status = st, remoteOpen = if (!st.active) false else cast.remoteOpen)
        syncCastForegroundService(st)
        if (st.active && st.ended) {
            val endKey = st.sessionId.ifBlank { st.mediaUrl }
            if (endKey.isNotBlank() && castAutoAdvancedKey != endKey) {
                castAutoAdvancedKey = endKey
                when {
                    st.source == Mode.FANQIE && st.mediaKind == "audio" && reader?.chapter?.valueOrNull?.nextId?.isNotEmpty() == true ->
                        turnChapter(+1)
                    settings.autoplayNext && playback.session?.let { s -> s.episodes.any { it.index > s.currentEpisodeIndex } } == true ->
                        episodeStep(+1)
                    settings.autoplayNext && (topOverlay == OverlayRoute.ShortFeed || inlineShortFeedActive) && playbackQueue?.step(+1) != null ->
                        shortStep(+1)
                }
            }
        }
    }

    private fun syncCastForegroundService(st: CastStatus) {
        val app = getApplication<Application>()
        if (!st.active) {
            CastForegroundService.stop(app)
            return
        }
        val hasNext = (playback.session?.let { s -> s.episodes.any { it.index > s.currentEpisodeIndex } } == true) ||
            (st.source == Mode.FANQIE && reader?.chapter?.valueOrNull?.nextId?.isNotEmpty() == true)
        CastForegroundService.update(
            context = app,
            deviceName = st.device?.name.orEmpty().ifBlank { "智能电视" },
            title = st.title.ifBlank { "Versa 投屏" },
            playing = st.transportState == "PLAYING" || st.transportState == "TRANSITIONING",
            isLive = st.isLive,
            hasNext = hasNext,
            isImage = st.mediaKind == "image",
        )
    }

    // ---------------------------------------------------------------- lifecycle

    fun onStart() = playback.resume()
    fun onStop(inPip: Boolean = inPictureInPicture) = playback.suspend(inPip)

    fun onResumed() {
        val r = update as? UpdateUi.Ready ?: return
        when {
            r.needsPermission && ApkInstall.allowed(getApplication()) -> installUpdate()
            r.installing && updateJob?.isActive != true -> update = r.copy(installing = false)
        }
    }

    fun trimMemory(level: Int) {
        CoreRuntime.trimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) imageLoader?.memoryCache?.clear()
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) prefetched.clear()
    }

    override fun onCleared() {
        CastForegroundService.stop(getApplication())
        playback.close()
        bridge?.stop()
        CoreRuntime.stop()
    }
}
