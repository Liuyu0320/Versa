package com.versa.mobile.ui

import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import com.versa.mobile.BuildConfig
import com.versa.mobile.core.TvDownload
import com.versa.mobile.core.TvUpdate
import java.io.File
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

sealed interface UpdateUi {
    data object Idle : UpdateUi
    data object Checking : UpdateUi
    data class Latest(val version: String) : UpdateUi
    data class Found(val update: TvUpdate) : UpdateUi
    data class Downloading(val update: TvUpdate, val done: Long, val total: Long) : UpdateUi
    data class Ready(
        val update: TvUpdate,
        val path: String,
        val needsPermission: Boolean = false,
        val installing: Boolean = false,
    ) : UpdateUi
    data class Failed(val message: String, val update: TvUpdate? = null) : UpdateUi
}

val UpdateUi.release: TvUpdate?
    get() = when (this) {
        is UpdateUi.Found -> update
        is UpdateUi.Downloading -> update
        is UpdateUi.Ready -> update
        is UpdateUi.Failed -> update
        else -> null
    }

internal fun checked(r: TvUpdate): UpdateUi = when {
    !r.newer -> UpdateUi.Latest(r.latest)
    r.asset.isEmpty() -> UpdateUi.Failed("新版本 ${r.latest} 暂无适配当前架构的手机安装包")
    else -> UpdateUi.Found(r)
}

internal fun downloadStep(update: TvUpdate, d: TvDownload): UpdateUi = when (d.state) {
    "downloading" -> UpdateUi.Downloading(update, d.done, d.total)
    "ready" -> UpdateUi.Ready(update, d.path)
    "failed" -> UpdateUi.Failed(d.error.ifEmpty { "下载失败" }, update)
    else -> UpdateUi.Found(update)
}

internal fun plainNotes(notes: String): String = notes.replace("**", "").replace("`", "").trim()

fun appVersionLine(): String =
    listOfNotNull(
        "v" + BuildConfig.VERSION_NAME.substringBefore('-'),
        "Android 手机版",
        Build.SUPPORTED_ABIS.firstOrNull(),
    ).joinToString(" · ")

sealed interface ApkInstallResult {
    data object SessionCommitted : ApkInstallResult
    data object StartedFallback : ApkInstallResult
    data class Failed(val message: String) : ApkInstallResult
}

sealed interface ApkInstallEvent {
    data object PendingUserAction : ApkInstallEvent
    data object Succeeded : ApkInstallEvent
    data object Aborted : ApkInstallEvent
    data class Failed(val message: String) : ApkInstallEvent
}

internal fun validateApkArchive(
    fileExists: Boolean,
    fileLength: Long,
    expectedPackage: String,
    parsedPackage: String?,
): String? = when {
    !fileExists || fileLength <= 0L -> "安装包文件不存在或为空，请重新下载"
    parsedPackage.isNullOrBlank() -> "安装包无法解析，可能与当前系统不兼容或文件损坏"
    parsedPackage != expectedPackage -> "安装包类型不匹配（当前 $expectedPackage，安装包 $parsedPackage）"
    else -> null
}

internal fun installEventFromStatus(status: Int, statusMessage: String?): ApkInstallEvent = when (status) {
    PackageInstaller.STATUS_PENDING_USER_ACTION -> ApkInstallEvent.PendingUserAction
    PackageInstaller.STATUS_SUCCESS -> ApkInstallEvent.Succeeded
    PackageInstaller.STATUS_FAILURE_ABORTED -> ApkInstallEvent.Aborted
    PackageInstaller.STATUS_FAILURE_STORAGE -> ApkInstallEvent.Failed("存储空间不足，无法安装更新")
    PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> ApkInstallEvent.Failed("安装包与当前设备不兼容")
    PackageInstaller.STATUS_FAILURE_CONFLICT -> ApkInstallEvent.Failed("与已安装应用签名冲突，请卸载后手动安装")
    PackageInstaller.STATUS_FAILURE_INVALID -> ApkInstallEvent.Failed(withDetail("安装包无效或解析失败", statusMessage))
    PackageInstaller.STATUS_FAILURE_BLOCKED -> ApkInstallEvent.Failed(withDetail("系统禁止安装此更新", statusMessage))
    else -> ApkInstallEvent.Failed(withDetail("安装失败", statusMessage))
}

internal fun applyInstallEvent(current: UpdateUi, event: ApkInstallEvent): Pair<UpdateUi, String?> {
    if (current !is UpdateUi.Ready) return current to null
    return when (event) {
        ApkInstallEvent.PendingUserAction -> current.copy(installing = false) to null
        ApkInstallEvent.Succeeded -> current.copy(installing = false) to "更新安装完成"
        ApkInstallEvent.Aborted -> current.copy(installing = false) to "已取消安装"
        is ApkInstallEvent.Failed -> UpdateUi.Failed(event.message, current.update) to null
    }
}

private fun withDetail(prefix: String, detail: String?): String {
    val clean = detail?.trim().orEmpty()
    return if (clean.isEmpty()) prefix else "$prefix（$clean）"
}

object ApkInstall {
    private const val TAG = "ApkInstall"
    internal const val ACTION_INSTALL_RESULT = "com.versa.mobile.action.INSTALL_RESULT"

    private val _events = MutableSharedFlow<ApkInstallEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<ApkInstallEvent> = _events

    internal fun emitEvent(event: ApkInstallEvent) {
        _events.tryEmit(event)
    }

    fun allowed(context: Context): Boolean = context.packageManager.canRequestPackageInstalls()

    fun start(context: Context, apk: File): ApkInstallResult {
        val archiveErr = validateApkArchive(
            fileExists = apk.isFile,
            fileLength = if (apk.isFile) apk.length() else 0L,
            expectedPackage = context.packageName,
            parsedPackage = if (apk.isFile && apk.length() > 0L) parseArchivePackageName(context, apk) else null,
        )
        if (archiveErr != null) return ApkInstallResult.Failed(archiveErr)
        return try {
            installViaSession(context, apk)
            ApkInstallResult.SessionCommitted
        } catch (t: Throwable) {
            Log.w(TAG, "PackageInstaller.Session failed, falling back to ACTION_VIEW", t)
            startViaActionView(context, apk)
        }
    }

    private fun parseArchivePackageName(context: Context, apk: File): String? {
        val pm = context.packageManager
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(apk.absolutePath, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(apk.absolutePath, 0)
        }
        return info?.packageName
    }

    private fun installViaSession(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        val length = apk.length()
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setSize(length)
            setAppPackageName(context.packageName)
        }
        val sessionId = installer.createSession(params)
        try {
            installer.openSession(sessionId).use { session ->
                session.openWrite("update.apk", 0, length).use { out ->
                    apk.inputStream().use { input -> input.copyTo(out, bufferSize = 64 * 1024) }
                    session.fsync(out)
                }
                val callback = Intent(context, ApkInstallReceiver::class.java).setAction(ACTION_INSTALL_RESULT)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                val pi = PendingIntent.getBroadcast(context, sessionId, callback, flags)
                session.commit(pi.intentSender)
            }
        } catch (t: Throwable) {
            runCatching { installer.abandonSession(sessionId) }
            throw t
        }
    }

    private fun startViaActionView(context: Context, apk: File): ApkInstallResult {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.update", apk)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return try {
            context.startActivity(intent)
            ApkInstallResult.StartedFallback
        } catch (_: ActivityNotFoundException) {
            ApkInstallResult.Failed("系统没有可用的安装包安装器")
        } catch (_: SecurityException) {
            ApkInstallResult.Failed("系统拒绝打开安装包")
        }
    }

    fun openPermissionSettings(context: Context): Boolean {
        val intents = listOf(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")),
            Intent(Settings.ACTION_SECURITY_SETTINGS),
        )
        return intents.any { intent ->
            try {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            } catch (_: ActivityNotFoundException) {
                false
            }
        }
    }
}

class ApkInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            val confirm: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_INTENT)
            }
            if (confirm == null) {
                ApkInstall.emitEvent(ApkInstallEvent.Failed("系统未返回安装确认页面"))
                return
            }
            try {
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                ApkInstall.emitEvent(ApkInstallEvent.PendingUserAction)
            } catch (_: ActivityNotFoundException) {
                ApkInstall.emitEvent(ApkInstallEvent.Failed("系统没有安装确认界面"))
            } catch (_: SecurityException) {
                ApkInstall.emitEvent(ApkInstallEvent.Failed("系统拒绝打开安装确认界面"))
            }
            return
        }
        ApkInstall.emitEvent(installEventFromStatus(status, message))
    }
}
