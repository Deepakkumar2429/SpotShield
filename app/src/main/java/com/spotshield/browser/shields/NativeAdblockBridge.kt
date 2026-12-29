package com.spotshield.browser.shields

/**
 * JNI bridge to `brave/adblock-rust` (`libspotshield_adblock.so`) and C++ browser bridge
 * (`libspotshield_native.so`). Falls back cleanly when native libraries are not yet compiled.
 */
object NativeAdblockBridge {
    val isRustNativeAvailable: Boolean

    init {
        isRustNativeAvailable = try {
            System.loadLibrary("spotshield_adblock")
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        }
    }

    external fun nativeCreateEngine(rules: String): Long
    external fun nativeShouldBlock(
        enginePtr: Long,
        url: String,
        sourceUrl: String,
        requestType: String
    ): Boolean

    external fun nativeCosmeticCss(enginePtr: Long, url: String): String
    external fun nativeDestroyEngine(enginePtr: Long)
}

object NativeBrowserBridge {
    val isCppNativeAvailable: Boolean

    init {
        isCppNativeAvailable = try {
            System.loadLibrary("spotshield_native")
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        }
    }

    external fun nativeGetEngineInfo(): String
    external fun nativeLogLifecycleEvent(eventName: String)
}
