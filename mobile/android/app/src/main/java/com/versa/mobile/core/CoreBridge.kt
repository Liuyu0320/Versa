package com.versa.mobile.core

import java.io.File

/**
 * JNI entry points of libversa_core.so. Must keep this exact package, name and
 * signatures: cmd/mobilecore exports `Java_com_versa_mobile_core_CoreBridge_*`.
 */
object CoreBridge {
    private var tried = false
    private var loadError: Throwable? = null

    @Volatile var isLoaded = false
        private set

    @Synchronized fun load(dataDir: File): Throwable? {
        if (!tried) {
            tried = true
            NativeCrash.redirectStderr(dataDir)
            loadError = try {
                System.loadLibrary("versa_core")
                null
            } catch (e: UnsatisfiedLinkError) {
                e
            } catch (e: SecurityException) {
                e
            }
            isLoaded = loadError == null
        }
        return loadError
    }

    external fun startCore(dataDir: String, cacheDir: String, configJson: String): String
    external fun stopCore()
    external fun trimMemory(level: Int)
}
