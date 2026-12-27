package com.zetilace.gallery.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object NativeCore {
    /** Loads the native library off the main thread and returns the core version. */
    suspend fun load(): Result<String> = withContext(Dispatchers.IO) {
        try {
            System.loadLibrary("zetilace")
            Result.success(nativeVersion())
        } catch (e: UnsatisfiedLinkError) {
            Result.failure(e)
        }
    }

    @JvmStatic
    private external fun nativeVersion(): String
}
