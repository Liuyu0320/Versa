package com.versa.mobile.core

import android.content.Context
import android.os.Build
import android.provider.Settings
import com.versa.mobile.BuildConfig
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed interface CoreStart {
    data class Ready(val endpoint: CoreEndpoint) : CoreStart
    data class LibraryMissing(val reason: String) : CoreStart
    data class Failed(val message: String) : CoreStart
}

/** Starts, stops and trims the in-process Go core through [CoreBridge]. */
object CoreRuntime {
    private const val STARTING = "starting"
    private const val CRASH_LOG = "crash.log"
    private const val PHASE_LOAD = "load"
    private const val PHASE_START = "start"
    private const val CRASH_LINES = 16
    private const val STDERR_LINES = 12

    fun dataDir(context: Context): File = context.filesDir.resolve("core").apply { mkdirs() }

    suspend fun start(context: Context, systemProxy: String): CoreStart = withContext(Dispatchers.IO) {
        val dataDir = dataDir(context)
        val marker = dataDir.resolve(STARTING)
        dataDir.resolve(CRASH_LOG).delete()
        marker.writeText(PHASE_LOAD)
        try {
            CoreBridge.load(dataDir)?.let { return@withContext CoreStart.LibraryMissing(it.message ?: it.toString()) }
            marker.writeText(PHASE_START)
            val config = CoreStartConfig(
                deviceId = deviceId(context),
                deviceName = deviceName(context),
                appVersion = BuildConfig.VERSION_NAME,
                systemProxy = systemProxy,
                enableRemoteWeb = false,
            )
            val raw = runCatching {
                CoreBridge.startCore(
                    dataDir.absolutePath,
                    context.cacheDir.resolve("core").apply { mkdirs() }.absolutePath,
                    CoreJson.encodeToString(CoreStartConfig.serializer(), config),
                )
            }.getOrElse { return@withContext CoreStart.Failed(it.message ?: it.toString()) }
            parse(raw)
        } finally {
            marker.delete()
        }
    }

    fun previousCrash(dataDir: File, device: String, nativeLines: List<String>?): String? {
        val phase = dataDir.resolve(STARTING).takeIf { it.exists() }?.readText()?.trim() ?: return null
        val step = if (phase == PHASE_LOAD) "加载 libversa_core.so" else "启动内核（startCore）"
        val log = dataDir.resolve(CRASH_LOG).takeIf { it.exists() }?.readLines()?.filter { it.isNotBlank() }.orEmpty()
        val stderr = if (log.isEmpty()) NativeCrash.tail(dataDir.resolve(NativeCrash.STDERR_LOG), STDERR_LINES) else emptyList()
        val sections = listOfNotNull(
            "上次启动时，应用在「$step」阶段意外中止。\n$device",
            when {
                log.isNotEmpty() -> (log.take(CRASH_LINES) + listOfNotNull("…（共 ${log.size} 行）".takeIf { log.size > CRASH_LINES })).joinToString("\n")
                stderr.isNotEmpty() -> "内核 stderr 最后 ${stderr.size} 行：\n" + stderr.joinToString("\n")
                else -> null
            },
            when {
                nativeLines == null -> "正在读取系统崩溃记录…"
                nativeLines.isNotEmpty() -> "系统崩溃记录（logcat -b crash）：\n" + nativeLines.joinToString("\n")
                log.isEmpty() && stderr.isEmpty() -> "未捕获到崩溃堆栈，可尝试点击重试或通过 adb logcat 排查。"
                else -> null
            },
        )
        return sections.joinToString("\n\n")
    }

    fun deviceLine(context: Context): String =
        "Android ${Build.VERSION.RELEASE}（API ${Build.VERSION.SDK_INT}）· ${File(context.applicationInfo.nativeLibraryDir).name}" +
            " · ${Build.MANUFACTURER} ${Build.MODEL} · ${BuildConfig.VERSION_NAME}"

    fun parse(raw: String): CoreStart {
        val endpoint = runCatching { CoreJson.decodeFromString(CoreEndpoint.serializer(), raw) }
            .getOrElse { return CoreStart.Failed("startCore 返回了无法解析的结果") }
        return when {
            endpoint.error.isNotEmpty() -> CoreStart.Failed(endpoint.error)
            endpoint.apiBaseUrl.isEmpty() || endpoint.token.isEmpty() -> CoreStart.Failed("startCore 没有返回 apiBaseUrl/token")
            else -> CoreStart.Ready(endpoint)
        }
    }

    fun stop() {
        if (CoreBridge.isLoaded) runCatching { CoreBridge.stopCore() }
    }

    fun trimMemory(level: Int) {
        if (CoreBridge.isLoaded) runCatching { CoreBridge.trimMemory(level) }
    }

    private fun deviceId(context: Context): String {
        val prefs = context.getSharedPreferences("core", Context.MODE_PRIVATE)
        return prefs.getString("deviceId", null) ?: "android-mobile-${UUID.randomUUID()}".also {
            prefs.edit().putString("deviceId", it).apply()
        }
    }

    private fun deviceName(context: Context): String {
        val name = runCatching {
            Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
        }.getOrNull()
        return name?.takeIf { it.isNotBlank() } ?: "${Build.MANUFACTURER} ${Build.MODEL}".trim()
    }
}
