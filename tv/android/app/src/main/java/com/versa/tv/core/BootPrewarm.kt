package com.versa.tv.core

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.versa.tv.image.CoverImages
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Listens for TV boot / quickboot / package update broadcasts and schedules a lightweight
 * delayed [BootPrewarmJobService] via [JobScheduler] once network is ready, so site probing,
 * homepage Discover fusion, and first-row poster images are already cached on disk before
 * the user opens Versa TV.
 */
class BootPrewarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == "android.intent.action.QUICKBOOT_POWERON" ||
            action == "com.htc.intent.action.QUICKBOOT_POWERON"
        ) {
            BootPrewarmScheduler.schedule(context.applicationContext, delayMs = 8_000L)
        }
    }
}

object BootPrewarmScheduler {
    private const val JOB_ID = 0x56455253 // "VERS"

    fun schedule(context: Context, delayMs: Long = 8_000L) {
        val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
        val component = ComponentName(context, BootPrewarmJobService::class.java)
        val info = JobInfo.Builder(JOB_ID, component)
            .setMinimumLatency(delayMs)
            .setOverrideDeadline(120_000L)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .build()
        runCatching { scheduler.schedule(info) }
            .onFailure { Log.w("BootPrewarm", "schedule failed: ${it.message}") }
    }
}

/**
 * Silent background prewarm job executed a few seconds after TV boot (once Wi-Fi/Ethernet is up):
 * 1. Starts the embedded Go core (idempotent if the user already opened the app).
 * 2. Invokes TVBox `discover?filter=prewarm=1`, which benchmarks sites (saving `tvbox_site_health.json`)
 *    and builds a fresh Discover homepage snapshot (saving `tvbox_discover_snapshot.json`).
 * 3. Pre-fetches the first 12 Discover poster covers into Coil's disk cache using stable URL keys.
 * 4. Finishes cleanly; never tears down the Go core if the user opened the app in the meantime.
 */
class BootPrewarmJobService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        job?.cancel()
        job = scope.launch {
            try {
                if (CoreRuntime.foregroundActive) return@launch
                val appCtx = applicationContext
                val started = withTimeoutOrNull(12_000L) {
                    CoreRuntime.start(appCtx, NativeReverseBridge.currentProxy(appCtx))
                } as? CoreStart.Ready ?: return@launch

                val client = CoreClient(started.endpoint)
                val page = withTimeoutOrNull(25_000L) {
                    runCatching {
                        client.feed(Mode.TVBOX, "discover", filter = mapOf("prewarm" to "1"))
                    }.getOrNull()
                }
                if (page != null && !CoreRuntime.foregroundActive) {
                    val covers = page.shelves
                        .asSequence()
                        .filter { !it.id.equals("history", ignoreCase = true) }
                        .flatMap { it.items.asSequence() }
                        .mapNotNull { card ->
                            card.cover.takeIf { it.isNotBlank() }?.let { client.imageUrl(it, card.source) }
                        }
                        .distinct()
                        .take(12)
                        .toList()
                    if (covers.isNotEmpty()) {
                        val loader = CoverImages.loader(appCtx, client)
                        val sem = Semaphore(4)
                        withTimeoutOrNull(12_000L) {
                            covers.map { url ->
                                async {
                                    sem.withPermit {
                                        runCatching {
                                            val req = ImageRequest.Builder(appCtx)
                                                .data(url)
                                                .memoryCachePolicy(CachePolicy.DISABLED)
                                                .diskCachePolicy(CachePolicy.ENABLED)
                                                .build()
                                            loader.execute(req)
                                        }
                                    }
                                }
                            }.awaitAll()
                        }
                    }
                }
            } catch (t: Throwable) {
                Log.w("BootPrewarm", "prewarm aborted: ${t.message}")
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        job?.cancel()
        return false
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
