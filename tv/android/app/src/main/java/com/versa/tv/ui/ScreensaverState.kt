package com.versa.tv.ui

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.Immutable
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Mutually exclusive screensaver playback modes. */
enum class ScreensaverMode(val label: String, val desc: String) {
    SINGLE_IMAGE("单张图片", "固定展示选中的一张图片"),
    SINGLE_VIDEO("单条视频", "循环播放选中的一条视频"),
    IMAGE_SLIDESHOW("图片轮播", "按设定时长轮播全部图片"),
    VIDEO_PLAYLIST("视频轮播", "依次轮播全部视频"),
    ;

    companion object {
        fun fromName(name: String?): ScreensaverMode =
            entries.firstOrNull { it.name == name } ?: IMAGE_SLIDESHOW
    }
}

/** Video scaling mode for screensaver playback (default FILL). */
enum class ScreensaverVideoScale(val label: String) {
    FILL("填充画面"),
    FIT("完整适配"),
    STRETCH("全屏拉伸"),
    ;

    companion object {
        fun fromName(name: String?): ScreensaverVideoScale =
            entries.firstOrNull { it.name == name } ?: FILL
    }
}

/** Position of the screensaver clock/date overlay (default BOTTOM_RIGHT). */
enum class ScreensaverClockPosition(val label: String) {
    TOP("上"),
    BOTTOM("下"),
    LEFT("左"),
    RIGHT("右"),
    TOP_LEFT("左上"),
    TOP_RIGHT("右上"),
    BOTTOM_LEFT("左下"),
    BOTTOM_RIGHT("右下"),
    CENTER("居中"),
    ;

    companion object {
        fun fromName(name: String?): ScreensaverClockPosition =
            entries.firstOrNull { it.name == name } ?: BOTTOM_RIGHT
    }
}

/** Five built-in visual styles for the screensaver clock/date display. */
enum class ScreensaverClockLayout(val label: String) {
    CLASSIC("经典极简"),
    EDITORIAL("竖排雅韵"),
    GLASS_CARD("玻璃卡片"),
    SPLIT_HERO("分栏大字"),
    MINIMAL_PILL("角标徽章"),
    ;

    companion object {
        fun fromName(name: String?): ScreensaverClockLayout =
            entries.firstOrNull { it.name == name } ?: CLASSIC
    }
}

@Immutable
data class ScreensaverItem(
    val id: String,
    val name: String,
    val filePath: String,
    val isVideo: Boolean,
    val isBuiltin: Boolean,
    /** Local thumbnail path: equals [filePath] for images, or an extracted JPEG frame for videos. */
    val thumbnailPath: String = if (isVideo) "" else filePath,
)

@Immutable
data class ScreensaverPrefs(
    val mode: ScreensaverMode = ScreensaverMode.IMAGE_SLIDESHOW,
    val selectedImagePath: String = "",
    val selectedVideoPath: String = "",
    /** Slideshow interval in seconds (default 15s). */
    val slideshowIntervalSec: Int = 15,
    val videoScale: ScreensaverVideoScale = ScreensaverVideoScale.FILL,
    val videoSoundEnabled: Boolean = false,
    /** Auto-enter screensaver after idle minutes (default 30 min; 0 = disabled). */
    val idleTimeoutMin: Int = 30,
    val showTime: Boolean = true,
    val showDate: Boolean = true,
    val showLunar: Boolean = true,
    val showFestival: Boolean = true,
    val clockPosition: ScreensaverClockPosition = ScreensaverClockPosition.BOTTOM_RIGHT,
    val clockLayout: ScreensaverClockLayout = ScreensaverClockLayout.CLASSIC,
)

/** Quality tier for downloadable default screensaver videos. */
enum class ScreensaverVideoQuality(val label: String) {
    HD_1080P("1080p"),
    ORIGINAL("原画"),
}

fun formatScreensaverSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L * 1024L -> "%.2f GB".format(bytes / (1024.0 * 1024.0 * 1024.0))
    bytes >= 1024L * 1024L -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> "%d KB".format((bytes / 1024L).coerceAtLeast(1L))
    else -> "$bytes B"
}

private const val SCREENSAVER_RELEASE_BASE =
    "https://github.com/Liuyu0320/Versa-Assets/releases/download/screensaver-assets-v1/"

private val SCREENSAVER_MIRRORS = listOf(
    "https://gh-proxy.com/",
    "https://hk.gh-proxy.com/",
    "https://gh-proxy.org/",
    "https://gh.ddlc.top/",
    "https://ghproxy.net/",
    "",
)

private fun releaseAssetUrls(fileName: String): List<String> =
    SCREENSAVER_MIRRORS.map { prefix -> "${prefix}${SCREENSAVER_RELEASE_BASE}${fileName}" }

@Immutable
data class BuiltinScreensaverAsset(
    val id: String,
    /** Exact filename (without extension) displayed to the user. */
    val title: String,
    val isVideo: Boolean,
    val thumbUrls: List<String>,
    /** Local & remote filename for images or Original-quality videos. */
    val fileName: String,
    val sizeBytes: Long,
    val urls: List<String>,
    /** Local & remote filename for 1080p TV-optimized videos. */
    val hdFileName: String = fileName,
    val hdSizeBytes: Long = sizeBytes,
    val hdUrls: List<String> = urls,
) {
    fun fileNameFor(quality: ScreensaverVideoQuality): String =
        if (isVideo && quality == ScreensaverVideoQuality.HD_1080P) hdFileName else fileName

    fun sizeBytesFor(quality: ScreensaverVideoQuality): Long =
        if (isVideo && quality == ScreensaverVideoQuality.HD_1080P) hdSizeBytes else sizeBytes

    fun urlsFor(quality: ScreensaverVideoQuality): List<String> =
        if (isVideo && quality == ScreensaverVideoQuality.HD_1080P) hdUrls else urls
}

/**
 * Curated 5 HD images + 6 videos (both 1080p TV edition and Original quality) hosted on
 * Liuyu0320/Versa-Assets GitHub Releases (screensaver-assets-v1) with China mirror fallback.
 */
val BUILTIN_SCREENSAVER_ASSETS: List<BuiltinScreensaverAsset> = listOf(
    BuiltinScreensaverAsset(
        id = "img_01_peixiuzhi",
        title = "裴秀智",
        isVideo = false,
        thumbUrls = releaseAssetUrls("img_01_peixiuzhi_thumb.jpg"),
        fileName = "builtin_img_01_peixiuzhi.jpeg",
        sizeBytes = 4_227_734L,
        urls = releaseAssetUrls("img_01_peixiuzhi.jpeg"),
    ),
    BuiltinScreensaverAsset(
        id = "img_02_sailinna",
        title = "赛琳娜·希声 战双帕弥什",
        isVideo = false,
        thumbUrls = releaseAssetUrls("img_02_sailinna_thumb.jpg"),
        fileName = "builtin_img_02_sailinna.jpg",
        sizeBytes = 1_867_179L,
        urls = releaseAssetUrls("img_02_sailinna.jpg"),
    ),
    BuiltinScreensaverAsset(
        id = "img_03_qingkong",
        title = "青空",
        isVideo = false,
        thumbUrls = releaseAssetUrls("img_03_qingkong_thumb.jpg"),
        fileName = "builtin_img_03_qingkong.jpeg",
        sizeBytes = 1_544_589L,
        urls = releaseAssetUrls("img_03_qingkong.jpeg"),
    ),
    BuiltinScreensaverAsset(
        id = "img_04_gaoda1",
        title = "高达1",
        isVideo = false,
        thumbUrls = releaseAssetUrls("img_04_gaoda1_thumb.jpg"),
        fileName = "builtin_img_04_gaoda1.webp",
        sizeBytes = 565_092L,
        urls = releaseAssetUrls("img_04_gaoda1.webp"),
    ),
    BuiltinScreensaverAsset(
        id = "img_05_gaoda2",
        title = "高达2",
        isVideo = false,
        thumbUrls = releaseAssetUrls("img_05_gaoda2_thumb.jpg"),
        fileName = "builtin_img_05_gaoda2.webp",
        sizeBytes = 240_444L,
        urls = releaseAssetUrls("img_05_gaoda2.webp"),
    ),
    BuiltinScreensaverAsset(
        id = "vid_01_goldengate",
        title = "Golden Gate Bridge",
        isVideo = true,
        thumbUrls = releaseAssetUrls("vid_01_goldengate_thumb.jpg"),
        fileName = "builtin_vid_01_goldengate_orig.mp4",
        sizeBytes = 334_980_639L,
        urls = releaseAssetUrls("vid_01_goldengate_orig.mp4"),
        hdFileName = "builtin_vid_01_goldengate_1080p.mp4",
        hdSizeBytes = 167_701_908L,
        hdUrls = releaseAssetUrls("vid_01_goldengate_1080p.mp4"),
    ),
    BuiltinScreensaverAsset(
        id = "vid_02_iceland",
        title = "冰岛",
        isVideo = true,
        thumbUrls = releaseAssetUrls("vid_02_iceland_thumb.jpg"),
        fileName = "builtin_vid_02_iceland_orig.mp4",
        sizeBytes = 2_062_739_538L,
        urls = releaseAssetUrls("vid_02_iceland_orig.mp4"),
        hdFileName = "builtin_vid_02_iceland_1080p.mp4",
        hdSizeBytes = 174_204_242L,
        hdUrls = releaseAssetUrls("vid_02_iceland_1080p.mp4"),
    ),
    BuiltinScreensaverAsset(
        id = "vid_03_shinkai",
        title = "新海诚",
        isVideo = true,
        thumbUrls = releaseAssetUrls("vid_03_shinkai_thumb.jpg"),
        fileName = "builtin_vid_03_shinkai_orig.mp4",
        sizeBytes = 247_305_093L,
        urls = releaseAssetUrls("vid_03_shinkai_orig.mp4"),
        hdFileName = "builtin_vid_03_shinkai_1080p.mp4",
        hdSizeBytes = 83_642_918L,
        hdUrls = releaseAssetUrls("vid_03_shinkai_1080p.mp4"),
    ),
    BuiltinScreensaverAsset(
        id = "vid_04_luoyang",
        title = "洛阳旧事 唐诗逸",
        isVideo = true,
        thumbUrls = releaseAssetUrls("vid_04_luoyang_thumb.jpg"),
        fileName = "builtin_vid_04_luoyang_orig.mp4",
        sizeBytes = 514_176_980L,
        urls = releaseAssetUrls("vid_04_luoyang_orig.mp4"),
        hdFileName = "builtin_vid_04_luoyang_1080p.mp4",
        hdSizeBytes = 138_702_476L,
        hdUrls = releaseAssetUrls("vid_04_luoyang_1080p.mp4"),
    ),
    BuiltinScreensaverAsset(
        id = "vid_05_garden",
        title = "言叶之庭",
        isVideo = true,
        thumbUrls = releaseAssetUrls("vid_05_garden_thumb.jpg"),
        fileName = "builtin_vid_05_garden_orig.mp4",
        sizeBytes = 630_192_422L,
        urls = releaseAssetUrls("vid_05_garden_orig.mp4"),
        hdFileName = "builtin_vid_05_garden_1080p.mp4",
        hdSizeBytes = 178_662_677L,
        hdUrls = releaseAssetUrls("vid_05_garden_1080p.mp4"),
    ),
    BuiltinScreensaverAsset(
        id = "vid_06_hongyin",
        title = "鸿音 唐诗逸x萨顶顶",
        isVideo = true,
        thumbUrls = releaseAssetUrls("vid_06_hongyin_thumb.jpg"),
        fileName = "builtin_vid_06_hongyin_orig.mp4",
        sizeBytes = 341_107_921L,
        urls = releaseAssetUrls("vid_06_hongyin_orig.mp4"),
        hdFileName = "builtin_vid_06_hongyin_1080p.mp4",
        hdSizeBytes = 95_960_269L,
        hdUrls = releaseAssetUrls("vid_06_hongyin_1080p.mp4"),
    ),
)

/** Local file storage, thumbnail extractor & downloader for Versa TV screensaver and custom wallpapers. */
class ScreensaverRepository(private val context: Context) {
    private val rootDir: File = File(context.filesDir, "screensaver")
    val imageDir: File = File(rootDir, "images")
    val videoDir: File = File(rootDir, "videos")
    private val thumbDir: File = File(rootDir, "thumbs")
    val bgDir: File = File(context.filesDir, "backgrounds")

    private fun ensureDirs() {
        imageDir.mkdirs()
        videoDir.mkdirs()
        thumbDir.mkdirs()
        bgDir.mkdirs()
    }

    private val builtinTitles: Map<String, String> = buildMap {
        BUILTIN_SCREENSAVER_ASSETS.forEach { asset ->
            put(asset.fileName, asset.title)
            if (asset.isVideo) {
                put(asset.hdFileName, asset.title)
            }
        }
    }

    fun isAssetDownloaded(asset: BuiltinScreensaverAsset, quality: ScreensaverVideoQuality): Boolean {
        val dir = if (asset.isVideo) videoDir else imageDir
        val target = File(dir, asset.fileNameFor(quality))
        return target.exists() && target.length() > 4096L
    }

    fun listImages(): List<ScreensaverItem> = scanDir(imageDir, isVideo = false)
    fun listVideos(): List<ScreensaverItem> = scanDir(videoDir, isVideo = true)

    private fun scanDir(dir: File, isVideo: Boolean): List<ScreensaverItem> {
        ensureDirs()
        val files = dir.listFiles()?.filter { it.isFile && it.length() > 0L && !it.name.endsWith(".part") }?.sortedBy { it.name }.orEmpty()
        return files.map { f ->
            val builtin = f.name.startsWith("builtin_")
            val label = builtinTitles[f.name] ?: f.nameWithoutExtension.removePrefix("user_").take(24)
            val thumb = if (isVideo) {
                ensureVideoThumb(f)?.absolutePath.orEmpty()
            } else {
                f.absolutePath
            }
            ScreensaverItem(
                id = f.absolutePath,
                name = label,
                filePath = f.absolutePath,
                isVideo = isVideo,
                isBuiltin = builtin,
                thumbnailPath = thumb,
            )
        }
    }

    private fun ensureVideoThumb(videoFile: File): File? {
        val dst = File(thumbDir, "${videoFile.nameWithoutExtension}.jpg")
        if (dst.exists() && dst.length() > 512L) return dst
        return runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(videoFile.absolutePath)
                val frame = retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.frameAtTime
                    ?: return@runCatching null
                dst.outputStream().use { out ->
                    frame.compress(Bitmap.CompressFormat.JPEG, 82, out)
                }
                frame.recycle()
                dst.takeIf { it.exists() && it.length() > 512L }
            } finally {
                runCatching { retriever.release() }
            }
        }.getOrNull()
    }

    fun deleteItem(path: String): Boolean {
        val f = File(path)
        val thumb = File(thumbDir, "${f.nameWithoutExtension}.jpg")
        if (thumb.exists()) thumb.delete()
        return f.exists() && f.delete()
    }

    /** Copies a user-picked SAF document URI into app storage so it persists across restarts. */
    suspend fun importUri(uri: Uri, targetDir: File, prefix: String, fallbackExt: String): File? = withContext(Dispatchers.IO) {
        ensureDirs()
        runCatching {
            val displayName = resolveDisplayName(uri)
            val ext = displayName.substringAfterLast('.', "").lowercase().takeIf { it.length in 2..5 } ?: fallbackExt
            val safeBase = displayName.substringBeforeLast('.').replace(Regex("[^\\p{L}\\p{N}_-]+"), "_").take(28).ifBlank { "media" }
            val dst = File(targetDir, "${prefix}_${System.currentTimeMillis()}_${safeBase}.$ext")
            context.contentResolver.openInputStream(uri)?.use { input ->
                dst.outputStream().use { output -> input.copyTo(output, bufferSize = 64 * 1024) }
            } ?: return@runCatching null
            if (dst.length() <= 0L) {
                dst.delete()
                null
            } else {
                if (targetDir == videoDir) ensureVideoThumb(dst)
                dst
            }
        }.getOrNull()
    }

    private fun resolveDisplayName(uri: Uri): String {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return c.getString(idx).orEmpty()
                }
            }
        }
        return uri.lastPathSegment.orEmpty()
    }

    /** Downloads user-selected built-in assets (images or 1080p/Original videos) with China mirror failover & live progress. */
    suspend fun downloadSelected(
        selections: List<Pair<BuiltinScreensaverAsset, ScreensaverVideoQuality>>,
        onProgress: (done: Int, total: Int, currentLabel: String, overallFraction: Float) -> Unit,
    ): Pair<Int, Int> = withContext(Dispatchers.IO) {
        ensureDirs()
        val missing = selections.filterNot { (asset, q) -> isAssetDownloaded(asset, q) }
        if (missing.isEmpty()) return@withContext 0 to 0
        var okCount = 0
        val totalCount = missing.size.toFloat()
        missing.forEachIndexed { idx, (asset, quality) ->
            ensureActive()
            val tag = if (asset.isVideo) " (${quality.label})" else ""
            val expectedBytes = asset.sizeBytesFor(quality)
            val baseLabel = "${asset.title}$tag"
            onProgress(idx, missing.size, baseLabel, idx / totalCount)
            val dir = if (asset.isVideo) videoDir else imageDir
            val fileName = asset.fileNameFor(quality)
            val dst = File(dir, fileName)
            val tmp = File(dir, "$fileName.part")
            var downloaded = false
            for (u in asset.urlsFor(quality)) {
                val ok = downloadFile(u, tmp, isVideo = asset.isVideo) { received ->
                    val fileFrac = if (expectedBytes > 0L) (received.toFloat() / expectedBytes.toFloat()).coerceIn(0f, 1f) else 0f
                    val overall = ((idx + fileFrac) / totalCount).coerceIn(0f, 1f)
                    onProgress(idx, missing.size, baseLabel, overall)
                }
                if (ok) {
                    if (dst.exists()) dst.delete()
                    if (tmp.renameTo(dst)) {
                        if (asset.isVideo) ensureVideoThumb(dst)
                        downloaded = true
                        break
                    }
                }
                tmp.delete()
            }
            if (downloaded) okCount++
        }
        onProgress(missing.size, missing.size, "", 1f)
        okCount to missing.size
    }

    private fun downloadFile(
        urlStr: String,
        dst: File,
        isVideo: Boolean = false,
        onBytes: (Long) -> Unit = {},
    ): Boolean {
        return runCatching {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 60_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36")
            }
            try {
                if (conn.responseCode !in 200..299) return@runCatching false
                val ct = conn.contentType.orEmpty().lowercase()
                if (ct.contains("text/html")) return@runCatching false
                val declaredLen = conn.contentLengthLong
                var totalRead = 0L
                var lastReportMs = 0L
                conn.inputStream.use { input ->
                    dst.outputStream().use { output ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            output.write(buf, 0, n)
                            totalRead += n
                            val now = System.currentTimeMillis()
                            if (now - lastReportMs >= 400L) {
                                lastReportMs = now
                                onBytes(totalRead)
                            }
                        }
                    }
                }
                onBytes(totalRead)
                if (totalRead <= 4096L) return@runCatching false
                if (declaredLen > 0L && totalRead < declaredLen) return@runCatching false
                // Magic-byte header check so truncated/HTML mirror responses are never accepted as valid media.
                val head = ByteArray(12)
                val readHead = dst.inputStream().use { it.read(head) }
                if (readHead < 8) return@runCatching false
                if (isVideo) {
                    // MP4/MOV ISO-BMFF box has "ftyp" at bytes 4..7
                    head[4] == 'f'.code.toByte() && head[5] == 't'.code.toByte() &&
                        head[6] == 'y'.code.toByte() && head[7] == 'p'.code.toByte()
                } else {
                    val isJpeg = head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte()
                    val isPng = head[0] == 0x89.toByte() && head[1] == 'P'.code.toByte() && head[2] == 'N'.code.toByte() && head[3] == 'G'.code.toByte()
                    val isWebp = head[0] == 'R'.code.toByte() && head[1] == 'I'.code.toByte() && head[2] == 'F'.code.toByte() && head[3] == 'F'.code.toByte()
                    isJpeg || isPng || isWebp
                }
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(false)
    }
}
