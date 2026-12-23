package com.versa.mobile.ui

import android.content.Context
import com.versa.mobile.core.CoreJson
import com.versa.mobile.core.MediaCard
import com.versa.mobile.core.Mode
import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/**
 * Strictly local-only favorites store for login-free platforms (e.g. TVbox).
 * Data stays exclusively in app-private storage (never uploaded) and supports
 * user-initiated JSON export & import via Android Storage Access Framework.
 */
@Serializable
data class LocalFavoriteEntry(
    val card: MediaCard,
    val savedAtMs: Long = 0L,
) {
    val key: String get() = "${card.source.id}:${card.id}"
}

@Serializable
data class LocalFavoritesBackup(
    val format: String = "versa-local-favorites-v1",
    val exportedAtMs: Long = 0L,
    val items: List<LocalFavoriteEntry> = emptyList(),
)

object LocalFavoritesCodec {
    fun encodeBackup(items: List<LocalFavoriteEntry>, nowMs: Long = System.currentTimeMillis()): String =
        CoreJson.encodeToString(LocalFavoritesBackup(exportedAtMs = nowMs, items = items))

    fun decodeBackup(raw: String): Result<List<LocalFavoriteEntry>> = runCatching {
        val text = raw.trim()
        require(text.isNotEmpty()) { "文件内容为空" }
        val backup = CoreJson.decodeFromString(LocalFavoritesBackup.serializer(), text)
        backup.items.filter { it.card.id.isNotBlank() }
    }

    /** Merges imported items into existing favorites without losing current entries; newer timestamp wins. */
    fun merge(existing: List<LocalFavoriteEntry>, incoming: List<LocalFavoriteEntry>): Pair<List<LocalFavoriteEntry>, Int> {
        val map = LinkedHashMap<String, LocalFavoriteEntry>()
        existing.forEach { map[it.key] = it }
        var added = 0
        for (item in incoming) {
            if (item.card.id.isBlank()) continue
            val prev = map[item.key]
            if (prev == null) {
                map[item.key] = item
                added++
            } else if (item.savedAtMs > prev.savedAtMs) {
                map[item.key] = item
            }
        }
        val sorted = map.values.sortedByDescending { it.savedAtMs }
        return sorted to added
    }
}

class LocalFavoritesStore(context: Context) {
    private val file = File(context.filesDir, "local_favorites.json")

    fun load(): List<LocalFavoriteEntry> = runCatching {
        if (!file.isFile) return emptyList()
        LocalFavoritesCodec.decodeBackup(file.readText()).getOrDefault(emptyList())
    }.getOrDefault(emptyList())

    fun save(items: List<LocalFavoriteEntry>) {
        runCatching {
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(LocalFavoritesCodec.encodeBackup(items))
            if (!tmp.renameTo(file)) {
                file.writeText(tmp.readText())
                tmp.delete()
            }
        }
    }
}

/**
 * Named local collection folder so users can choose which folder to save a video into
 * when tapping "收藏" on Douyin / TikTok / Hongguo.
 */
@Serializable
data class CollectionFolder(
    val id: String,
    val name: String,
    val items: List<MediaCard> = emptyList(),
)

@Serializable
private data class CollectionFoldersPayload(
    val folders: List<CollectionFolder> = emptyList(),
)

class CollectionFoldersStore(context: Context) {
    private val file = File(context.filesDir, "collection_folders.json")

    fun load(): List<CollectionFolder> {
        val loaded = runCatching {
            if (!file.isFile) null
            else CoreJson.decodeFromString(CollectionFoldersPayload.serializer(), file.readText()).folders
        }.getOrNull()
        if (!loaded.isNullOrEmpty()) return loaded
        return listOf(
            CollectionFolder(id = "default", name = "默认收藏夹"),
            CollectionFolder(id = "later", name = "稍后再看"),
            CollectionFolder(id = "highlights", name = "精选合集"),
        )
    }

    fun save(folders: List<CollectionFolder>) {
        runCatching {
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(CoreJson.encodeToString(CollectionFoldersPayload(folders)))
            if (!tmp.renameTo(file)) {
                file.writeText(tmp.readText())
                tmp.delete()
            }
        }
    }
}

/**
 * Login-free platforms use local "收藏" for bottom tab #2;
 * login-based platforms use cloud "关注" (showing real follows/bangumi/subs when signed in).
 */
internal fun isLoginFreeMode(mode: Mode): Boolean = mode == Mode.TVBOX

/** Primary cloud follow / tracking / subscription channel tabs per login-capable platform. */
internal fun cloudFollowChannelsFor(mode: Mode): List<Pair<String, String>> = when (mode) {
    Mode.BILI -> listOf("dynamic" to "关注动态", "mine" to "追番与收藏")
    Mode.DOUYIN -> listOf("notices" to "消息通知", "follow" to "关注动态")
    Mode.TIKTOK -> listOf("following" to "关注")
    Mode.YOUTUBE -> listOf("subs" to "订阅频道", "library" to "媒体库")
    Mode.LIVE -> listOf("live" to "正在开播", "all" to "全部关注")
    Mode.HONGGUO -> listOf("track" to "我的追剧")
    Mode.RENREN -> listOf("mine" to "我的追剧")
    Mode.XIMALAYA -> listOf("mine" to "我的订阅")
    Mode.FANQIE -> listOf("shelf" to "我的书架")
    Mode.TVBOX -> emptyList()
}
