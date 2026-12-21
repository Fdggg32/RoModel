package com.logosforgestudios.romodel

import android.app.Application
import com.logosforgestudios.romodel.nativebridge.NativeMeshEngine

class RoModelApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Trigger early JNI native library check (safe fallback if unavailable)
        NativeMeshEngine.isNativeLoaded
    }
}
