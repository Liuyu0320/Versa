package com.versa.tv.image

import android.content.Context
import android.graphics.ImageDecoder
import android.os.Build
import androidx.annotation.RequiresApi
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DecodeResult
import coil3.decode.Decoder
import coil3.decode.ImageSource
import coil3.disk.DiskCache
import coil3.fetch.SourceFetchResult
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.intercept.Interceptor
import coil3.request.ImageResult
import coil3.request.Options
import coil3.request.crossfade
import coil3.size.pxOrElse
import com.versa.tv.core.CoreClient
import java.nio.ByteBuffer
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okio.BufferedSource
import okio.Path.Companion.toOkioPath

object CoverImages {
    /**
     * Coil loader for posters and covers. Requests go through [CoreClient.http], so `/api/v1/image`
     * calls carry the Bearer token. Boxes that can decode HEIF say so in `Accept`; older ones ask the
     * core's image proxy for JPEG instead.
     */
    fun loader(context: Context, client: CoreClient): ImageLoader {
        // Dedicated Dispatcher & tighter readTimeout so slow/dead cover CDNs NEVER starve
        // CoreClient API calls (/feed, /detail, /play) sharing 127.0.0.1.
        val imageDispatcher = okhttp3.Dispatcher().apply {
            maxRequests = 24
            maxRequestsPerHost = 12
        }
        val http = client.http.newBuilder()
            .dispatcher(imageDispatcher)
            .connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .addInterceptor { chain ->
                val req = chain.request()
                if (client.isCoreUrl(req.url) && req.header("Accept") == null) {
                    chain.proceed(req.newBuilder().header("Accept", ACCEPT).build())
                } else {
                    chain.proceed(req)
                }
            }
            .build()
        @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
        val decodeDispatcher = kotlinx.coroutines.Dispatchers.IO.limitedParallelism(3)
        return ImageLoader.Builder(context)
            .components {
                add(StableCoverCacheKeyInterceptor())
                if (Build.VERSION.SDK_INT >= 28) add(HeifDecoder.Factory())
                add(OkHttpNetworkFetcherFactory(callFactory = { http }))
            }
            .decoderCoroutineContext(decodeDispatcher)
            .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.14).build() }
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve("covers").toOkioPath())
                    .maxSizeBytes(128L * 1024 * 1024)
                    .build()
            }
            .crossfade(100)
            .build()
    }

    private val ACCEPT = if (Build.VERSION.SDK_INT >= 28) {
        // Avoid image/avif on TV boxes/emulators where software AV1 decoding stalls or fails.
        "image/heic,image/heif,image/webp,image/jpeg,image/png,*/*;q=0.5"
    } else {
        "image/webp,image/jpeg,image/png;q=0.9"
    }
}

/**
 * Strips the core's ephemeral loopback port & Bearer token from `/api/v1/image?url=...`
 * when computing Coil's memory/disk cache keys so posters pre-warmed at TV boot or cached
 * in a previous session hit disk instantly on cold start.
 */
private class StableCoverCacheKeyInterceptor : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val req = chain.request
        val data = req.data as? String
        if (data != null && req.diskCacheKey == null && data.contains("/api/v1/image?")) {
            val raw = data.toHttpUrlOrNull()?.queryParameter("url")?.takeIf { it.isNotBlank() }
            if (raw != null) {
                val updated = req.newBuilder()
                    .diskCacheKey("cover:$raw")
                    .memoryCacheKey("cover:$raw")
                    .build()
                return chain.withRequest(updated).proceed()
            }
        }
        return chain.proceed()
    }
}

/**
 * Decodes HEIC/HEIF covers (Hongguo) with the platform `ImageDecoder`, which uses the
 * hardware HEVC decoder from Android 9. Coil's own `StaticImageDecoder` only starts at API 29.
 */
@RequiresApi(28)
class HeifDecoder(private val source: ImageSource, private val options: Options) : Decoder {
    override suspend fun decode(): DecodeResult {
        val bytes = source.source().use { it.readByteArray() }
        var sampled = false
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
            val w = info.size.width
            val h = info.size.height
            val tw = options.size.width.pxOrElse { w }
            val th = options.size.height.pxOrElse { h }
            val scale = minOf(tw.toFloat() / w, th.toFloat() / h)
            if (scale < 1f) {
                sampled = true
                decoder.setTargetSize((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
            }
            decoder.isMutableRequired = false
        }
        return DecodeResult(image = bitmap.asImage(), isSampled = sampled)
    }

    class Factory : Decoder.Factory {
        override fun create(result: SourceFetchResult, options: Options, imageLoader: ImageLoader): Decoder? =
            if (isHeif(result.source.source())) HeifDecoder(result.source, options) else null
    }

    companion object {
        private val BRANDS = setOf("heic", "heix", "hevc", "hevx", "heim", "heis", "mif1", "msf1")

        /** ISO-BMFF `ftyp` box with a HEIF major brand, read without consuming [source]. */
        fun isHeif(source: BufferedSource): Boolean {
            val peek = source.peek()
            if (!peek.request(12)) return false
            val header = peek.readByteArray(12)
            if (String(header, 4, 4, Charsets.US_ASCII) != "ftyp") return false
            return String(header, 8, 4, Charsets.US_ASCII) in BRANDS
        }
    }
}
